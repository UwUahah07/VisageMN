package com.visagemn

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.util.zip.ZipInputStream

class PluginStore(private val context: Context) {
    private val root get() = context.filesDir.resolve("plugins").also { it.mkdirs() }
    private val preferences get() = context.getSharedPreferences("plugins", Context.MODE_PRIVATE)

    fun import(uri: Uri): PluginRecord {
        val entries = mutableMapOf<String, ByteArray>()
        var totalBytes = 0L
        var entryCount = 0
        ZipInputStream(context.contentResolver.openInputStream(uri) ?: error("Cannot open plugin archive")).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                require(++entryCount <= MAX_ARCHIVE_ENTRIES) { "Plugin archive has too many entries" }
                val name = entry.name.replace('\\', '/')
                require(!name.startsWith('/') && !Regex("^[A-Za-z]:").containsMatchIn(name) && name.split('/').none { it == ".." }) {
                    "Invalid plugin archive path"
                }
                if (!entry.isDirectory && (name == "plugin.json" || name.endsWith(".js"))) {
                    require(entries.size < MAX_PLUGIN_FILES) { "Plugin has too many script files" }
                    val bytes = zip.readBounded(MAX_PLUGIN_FILE_BYTES)
                    totalBytes += bytes.size
                    require(totalBytes <= MAX_PLUGIN_TOTAL_BYTES) { "Plugin package is too large" }
                    require(entries.put(name, bytes) == null) { "Duplicate plugin file: $name" }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        val manifest = JSONObject(String(entries["plugin.json"] ?: error("plugin.json is missing"), Charsets.UTF_8))
        val id = manifest.getString("id")
        require(id.matches(Regex("[A-Za-z0-9._-]{1,80}")) && id != "." && id != "..") { "Invalid plugin id" }
        val main = manifest.getString("main")
        require(main.endsWith(".js") && !main.startsWith('/') && main.split('/').none { it.isBlank() || it == "." || it == ".." }) {
            "Invalid main script path"
        }
        val script = String(entries[main] ?: error("Main script not found: $main"), Charsets.UTF_8)
        val permissions = manifest.optJSONArray("permissions")?.let { array ->
            buildSet { for (index in 0 until array.length()) add(array.getString(index)) }
        }.orEmpty()
        val normalizedManifest = JSONObject(manifest.toString()).put("permissions", org.json.JSONArray(permissions))
        val directory = root.resolve(id)
        val temporary = root.resolve(".$id-importing")
        temporary.deleteRecursively()
        check(temporary.mkdirs()) { "Could not prepare plugin storage" }
        try {
            temporary.resolve("main.js").writeText(script)
            temporary.resolve("plugin.json").writeText(normalizedManifest.toString(2))
            val previous = root.resolve(".$id-previous")
            previous.deleteRecursively()
            if (directory.exists() && !directory.renameTo(previous)) error("Could not replace the previous plugin")
            if (!temporary.renameTo(directory)) {
                if (previous.exists()) previous.renameTo(directory)
                error("Could not install plugin files")
            }
            previous.deleteRecursively()
        } catch (error: Throwable) {
            temporary.deleteRecursively()
            throw error
        }
        preferences.edit().putBoolean(id, true).apply()
        return recordFrom(directory, permissions)
    }

    fun list(): List<PluginRecord> = root.listFiles().orEmpty()
        .filter { it.isDirectory && !it.name.startsWith(".") }
        .mapNotNull { dir -> runCatching { recordFrom(dir) }.getOrNull() }
        .sortedBy { it.name.lowercase() }

    fun setEnabled(id: String, enabled: Boolean) {
        require(id.matches(Regex("[A-Za-z0-9._-]{1,80}")) && id != "." && id != "..") { "Invalid plugin id" }
        preferences.edit().putBoolean(id, enabled).apply()
    }

    private fun recordFrom(directory: java.io.File, parsedPermissions: Set<String>? = null): PluginRecord {
        val manifest = JSONObject(directory.resolve("plugin.json").readText())
        val id = manifest.getString("id")
        require(id == directory.name && id.matches(Regex("[A-Za-z0-9._-]{1,80}")) && id != "." && id != "..") { "Invalid stored plugin id" }
        val permissions = parsedPermissions ?: manifest.optJSONArray("permissions")?.let { array ->
            buildSet { for (index in 0 until array.length()) add(array.getString(index)) }
        }.orEmpty()
        return PluginRecord(
            id = id,
            name = manifest.optString("name", id),
            version = manifest.optString("version", "1.0"),
            main = manifest.getString("main"),
            script = directory.resolve("main.js").readText(),
            enabled = preferences.getBoolean(id, true),
            permissions = permissions
        )
    }

    private fun ZipInputStream.readBounded(limit: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            total += count
            require(total <= limit) { "Plugin file is too large" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private companion object {
        const val MAX_ARCHIVE_ENTRIES = 500
        const val MAX_PLUGIN_FILES = 100
        const val MAX_PLUGIN_FILE_BYTES = 1024 * 1024
        const val MAX_PLUGIN_TOTAL_BYTES = 5L * 1024 * 1024
    }
}
