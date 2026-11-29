package com.visagemn

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.util.zip.ZipInputStream

class PluginStore(private val context: Context) {
    private val root get() = context.filesDir.resolve("plugins").also { it.mkdirs() }

    fun import(uri: Uri): PluginRecord {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(context.contentResolver.openInputStream(uri) ?: error("Cannot open plugin archive")).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name.replace('\\', '/')
                require(!name.startsWith('/') && name.split('/').none { it == ".." }) { "Invalid plugin archive path" }
                if (!entry.isDirectory && (name == "plugin.json" || name.endsWith(".js"))) {
                    require(entries.size < 20) { "Plugin has too many files" }
                    val bytes = zip.readBytes()
                    require(bytes.size <= 1024 * 1024) { "Plugin file is too large" }
                    entries[name] = bytes
                }
                zip.closeEntry(); entry = zip.nextEntry
            }
        }
        val manifest = JSONObject(String(entries["plugin.json"] ?: error("plugin.json is missing"), Charsets.UTF_8))
        val id = manifest.getString("id")
        require(id.matches(Regex("[A-Za-z0-9._-]{1,80}"))) { "Invalid plugin id" }
        val main = manifest.getString("main")
        require(main.endsWith(".js") && !main.contains("..") && !main.startsWith("/")) { "Invalid main script path" }
        val script = String(entries[main] ?: error("Main script not found: $main"), Charsets.UTF_8)
        val directory = root.resolve(id).also { it.mkdirs() }
        directory.resolve("main.js").writeText(script)
        directory.resolve("plugin.json").writeText(manifest.toString(2))
        context.getSharedPreferences("plugins", Context.MODE_PRIVATE).edit().putBoolean(id, true).apply()
        return PluginRecord(id, manifest.optString("name", id), manifest.optString("version", "1.0"), main, script, true)
    }

    fun list(): List<PluginRecord> = root.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { dir ->
        runCatching {
            val manifest = JSONObject(dir.resolve("plugin.json").readText())
            val id = manifest.getString("id")
            PluginRecord(id, manifest.optString("name", id), manifest.optString("version", "1.0"), manifest.getString("main"), dir.resolve("main.js").readText(), context.getSharedPreferences("plugins", Context.MODE_PRIVATE).getBoolean(id, true))
        }.getOrNull()
    }.sortedBy { it.name.lowercase() }

    fun setEnabled(id: String, enabled: Boolean) { context.getSharedPreferences("plugins", Context.MODE_PRIVATE).edit().putBoolean(id, enabled).apply() }
}
