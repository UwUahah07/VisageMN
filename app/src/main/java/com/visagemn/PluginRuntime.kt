package com.visagemn

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.util.Collections
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** ZIP operations stay in the host app and are limited to SAF items explicitly selected by the user. */
class ArchiveOperations(private val context: Context) {
    fun archive(selected: List<Uri>, directory: DocumentFile): String {
        require(selected.isNotEmpty()) { "Select at least one item first." }
        val firstName = displayName(selected.first())
        val base = if (selected.size == 1) firstName.substringBeforeLast('.', firstName).ifBlank { "archive" } + ".zip" else "archive.zip"
        val output = directory.createFile("application/zip", uniqueName(directory, base)) ?: error("Could not create ZIP file")
        try {
            ZipOutputStream(BufferedOutputStream(context.contentResolver.openOutputStream(output.uri) ?: error("Could not open output"))).use { zip ->
                selected.forEach { uri ->
                    val file = DocumentFile.fromSingleUri(context, uri) ?: error("Could not access selected item")
                    require(!file.isDirectory) { "Select files only for this archive operation." }
                    zip.putNextEntry(java.util.zip.ZipEntry(safeName(displayName(uri))))
                    val input = context.contentResolver.openInputStream(uri) ?: error("Could not read ${displayName(uri)}")
                    input.use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        } catch (error: Throwable) {
            output.delete()
            throw error
        }
        return "Created ${output.name}"
    }

    fun extract(selected: List<Uri>, directory: DocumentFile): String {
        require(selected.size == 1) { "Select one ZIP file to extract." }
        val uri = selected.single()
        val archiveName = displayName(uri)
        val base = archiveName.substringBeforeLast('.', archiveName).ifBlank { "extracted" }
        val target = directory.createDirectory(uniqueName(directory, base)) ?: error("Could not create extraction folder")
        var entries = 0
        var totalBytes = 0L
        try {
            ZipInputStream(BufferedInputStream(context.contentResolver.openInputStream(uri) ?: error("Could not read archive"))).use { input ->
                var entry = input.nextEntry
                while (entry != null) {
                    require(++entries <= MAX_ENTRIES) { "Archive contains too many entries." }
                    val parts = safeEntryParts(entry.name)
                    var parent = target
                    parts.dropLast(1).forEach { segment ->
                        parent = parent.findFile(segment) ?: parent.createDirectory(segment) ?: error("Could not create folder")
                    }
                    if (entry.isDirectory) {
                        if (parent.findFile(parts.last()) == null) parent.createDirectory(parts.last()) ?: error("Could not create folder")
                    } else {
                        val output = parent.createFile("application/octet-stream", parts.last()) ?: error("Could not create ${parts.last()}")
                        try {
                            val stream = context.contentResolver.openOutputStream(output.uri) ?: error("Could not write ${parts.last()}")
                            stream.use { totalBytes += copyBounded(input, it, MAX_TOTAL_UNCOMPRESSED_BYTES - totalBytes) }
                        } catch (error: Throwable) {
                            output.delete()
                            throw error
                        }
                    }
                    input.closeEntry()
                    entry = input.nextEntry
                }
            }
        } catch (error: Throwable) {
            deleteRecursively(target)
            throw error
        }
        return "Extracted $entries entr${if (entries == 1) "y" else "ies"} to ${target.name}"
    }

    private fun safeEntryParts(raw: String): List<String> {
        val path = raw.replace('\\', '/')
        require(path.isNotBlank() && !path.startsWith('/') && !Regex("^[A-Za-z]:").containsMatchIn(path)) { "Invalid ZIP path" }
        val parts = path.removeSuffix("/").split('/')
        require(parts.isNotEmpty() && parts.all { it.isNotBlank() && it != "." && it != ".." }) { "Unsafe ZIP entry: $raw" }
        return parts
    }

    private fun copyBounded(input: InputStream, output: java.io.OutputStream, remaining: Long): Long {
        require(remaining >= 0) { "Archive exceeds the extraction size limit." }
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var copied = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            require(copied + read <= remaining) { "Archive exceeds the extraction size limit." }
            output.write(buffer, 0, read)
            copied += read
        }
        return copied
    }

    private fun deleteRecursively(file: DocumentFile) {
        if (file.isDirectory) file.listFiles().forEach(::deleteRecursively)
        file.delete()
    }
    private fun displayName(uri: Uri): String = DocumentFile.fromSingleUri(context, uri)?.name ?: "file"
    private fun safeName(name: String): String = name.substringAfterLast('/').substringAfterLast('\\').ifBlank { "file" }
    private fun uniqueName(dir: DocumentFile, base: String): String {
        if (dir.findFile(base) == null) return base
        val stem = base.substringBeforeLast('.', base)
        val ext = base.substringAfterLast('.', "")
        var index = 1
        while (dir.findFile(if (ext.isEmpty()) "$stem ($index)" else "$stem ($index).$ext") != null) index++
        return if (ext.isEmpty()) "$stem ($index)" else "$stem ($index).$ext"
    }
    private companion object {
        const val MAX_ENTRIES = 5_000
        const val MAX_TOTAL_UNCOMPRESSED_BYTES = 512L * 1024 * 1024
    }
}

/** A single-script WebView runtime with bounded startup and explicit teardown. */
class PluginRuntime(private val context: Context) {
    private val webView = WebView(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var destroyed = false
    private var bridge: Bridge? = null
    private var loadCallback: ((List<PluginCommand>) -> Unit)? = null
    private var loadFinished = false
    private val timeout = Runnable { finishLoad(emptyList(), "Plugin startup timed out") }

    init {
        webView.settings.javaScriptEnabled = true
        webView.settings.allowFileAccess = false
        webView.settings.allowContentAccess = false
        webView.settings.domStorageEnabled = false
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
        }
    }

    fun load(plugin: PluginRecord, selected: List<Uri>, directory: DocumentFile, onReady: (List<PluginCommand>) -> Unit) {
        if (destroyed) return
        mainHandler.removeCallbacks(timeout)
        loadFinished = false
        loadCallback = onReady
        val host = Bridge(
            ArchiveOperations(context), selected, directory, plugin.permissions,
            onRegistered = { if (!loadFinished) finishLoad(it, null) },
            notify = { message -> PluginEvents.notify(message) }
        )
        bridge = host
        webView.removeJavascriptInterface("AndroidHost")
        webView.addJavascriptInterface(host, "AndroidHost")
        val bootstrap = """
            window.__commands = [];
            window.Visage = {
              registerCommand: function(command) {
                if (command && command.id && command.label && typeof command.run === 'function') {
                  AndroidHost.registerCommand(String(command.id), String(command.label));
                  if (!window.__commands.some(function(existing) { return existing.id === command.id; })) window.__commands.push(command);
                }
              },
              archiveSelected: function() { AndroidHost.archiveSelected(); },
              extractSelected: function() { AndroidHost.extractSelected(); },
              log: function(message) { AndroidHost.log(String(message)); }
            };
        """.trimIndent()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
            override fun onPageFinished(view: WebView, url: String) {
                if (destroyed || loadFinished) return
                val source = "try {\n$bootstrap\n${plugin.script}\nAndroidHost.scriptFinished();\n} catch (e) { AndroidHost.scriptFailed(String(e)); }"
                view.evaluateJavascript(source, null)
            }
        }
        mainHandler.postDelayed(timeout, LOAD_TIMEOUT_MS)
        webView.loadDataWithBaseURL(
            "https://visagemn.invalid/",
            "<html><head><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; script-src 'unsafe-inline'; connect-src 'none'; img-src 'none'; style-src 'none'\"></head><body></body></html>",
            "text/html", "UTF-8", null
        )
    }

    private fun finishLoad(commands: List<PluginCommand>, error: String?) {
        if (destroyed || loadFinished) return
        loadFinished = true
        mainHandler.removeCallbacks(timeout)
        if (error != null) PluginEvents.notify(error)
        val callback = loadCallback
        loadCallback = null
        callback?.invoke(commands)
    }

    fun run(commandId: String) {
        if (destroyed || !loadFinished || bridge?.commands?.none { it.id == commandId } != false) return
        webView.evaluateJavascript(
            "(function(){var c=window.__commands.find(function(x){return x.id===${JSONObject.quote(commandId)}});if(c)c.run();})()",
            null
        )
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        mainHandler.removeCallbacks(timeout)
        loadCallback = null
        bridge = null
        webView.removeJavascriptInterface("AndroidHost")
        webView.stopLoading()
        webView.destroy()
    }

    private class Bridge(
        private val operations: ArchiveOperations,
        private val selected: List<Uri>,
        private val directory: DocumentFile,
        private val permissions: Set<String>,
        private val onRegistered: (List<PluginCommand>) -> Unit,
        private val notify: (String) -> Unit
    ) {
        private val registeredCommands = Collections.synchronizedList(mutableListOf<PluginCommand>())
        val commands: List<PluginCommand> get() = synchronized(registeredCommands) { registeredCommands.toList() }

        @JavascriptInterface fun registerCommand(id: String, label: String) {
            if (!PluginCommandRules.isValid(id, label)) return
            synchronized(registeredCommands) {
                if (registeredCommands.none { it.id == id } && registeredCommands.size < MAX_COMMANDS) {
                    registeredCommands.add(PluginCommand(id, label))
                }
            }
        }
        @JavascriptInterface fun scriptFinished() { onRegistered(commands) }
        @JavascriptInterface fun scriptFailed(message: String) { PluginEvents.notify("Plugin script failed: ${message.take(200)}"); onRegistered(emptyList()) }
        @JavascriptInterface fun archiveSelected() {
            if (!permissions.contains(PERMISSION_ARCHIVE)) return notify("Plugin lacks permission: $PERMISSION_ARCHIVE")
            runCatching { operations.archive(selected, directory) }.onSuccess(notify).onFailure { notify(it.message ?: "Archive failed") }
        }
        @JavascriptInterface fun extractSelected() {
            if (!permissions.contains(PERMISSION_EXTRACT)) return notify("Plugin lacks permission: $PERMISSION_EXTRACT")
            runCatching { operations.extract(selected, directory) }.onSuccess(notify).onFailure { notify(it.message ?: "Extraction failed") }
        }
        @JavascriptInterface fun log(message: String) { notify(message.take(300)) }

        private companion object {
            const val PERMISSION_ARCHIVE = "files.archive"
            const val PERMISSION_EXTRACT = "files.extract"
            const val MAX_COMMANDS = 50
        }
    }

    private companion object { const val LOAD_TIMEOUT_MS = 15_000L }
}

object PluginCommandRules {
    fun isValid(id: String, label: String): Boolean =
        id.matches(Regex("[A-Za-z0-9._-]{1,80}")) && label.isNotBlank() && label.length <= 100
}

object PluginEvents {
    @Volatile var onMessage: ((String) -> Unit)? = null
    fun notify(message: String) { onMessage?.invoke(message) }
}
