package com.visagemn

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { VisageApp() } }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable private fun VisageApp() {
        val store = remember { PluginStore(this) }
        var root by remember { mutableStateOf<DocumentFile?>(null) }
        var current by remember { mutableStateOf<DocumentFile?>(null) }
        var entries by remember { mutableStateOf<List<DocumentFile>>(emptyList()) }
        val selected = remember { mutableStateListOf<Uri>() }
        var plugins by remember { mutableStateOf(store.list()) }
        var commands by remember { mutableStateOf<List<PluginCommand>>(emptyList()) }
        var activeRuntime by remember { mutableStateOf<PluginRuntime?>(null) }
        var notice by remember { mutableStateOf("Choose a folder to get started") }
        var showSettings by remember { mutableStateOf(false) }

        fun refresh() {
            entries = current?.listFiles()?.sortedWith(
                compareBy<DocumentFile>({ !it.isDirectory }, { it.name?.lowercase() ?: "" })
            ).orEmpty()
        }

        val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                root = DocumentFile.fromTreeUri(this, uri)
                current = root
                selected.clear()
                refresh()
                notice = "Folder opened"
            }
        }
        val pluginPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) runCatching { store.import(uri) }
                .onSuccess { plugins = store.list(); notice = "Imported ${it.name}" }
                .onFailure { notice = it.message ?: "Plugin import failed" }
        }
        DisposableEffect(Unit) {
            PluginEvents.onMessage = { message -> runOnUiThread { notice = message; refresh() } }
            onDispose { PluginEvents.onMessage = null; activeRuntime?.destroy() }
        }

        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                title = { Text("Plugins") },
                text = {
                    Column {
                        Button(onClick = { pluginPicker.launch(arrayOf("application/zip", "application/octet-stream")) }) {
                            Text("Import plugin archive")
                        }
                        Spacer(Modifier.height(8.dp))
                        if (plugins.isEmpty()) Text("No plugins imported")
                        plugins.forEach { plugin ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(plugin.name)
                                    Text("v${plugin.version} • ${plugin.id}", style = MaterialTheme.typography.bodySmall)
                                }
                                Switch(
                                    checked = plugin.enabled,
                                    onCheckedChange = { value -> store.setEnabled(plugin.id, value); plugins = store.list() }
                                )
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Done") } }
            )
        }

        Scaffold(topBar = {
            TopAppBar(title = { Text("VisageMN") }, actions = {
                TextButton(onClick = { showSettings = true }) { Text("Plugins") }
                TextButton(onClick = { folderPicker.launch(null) }) { Text("Folder") }
            })
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(12.dp)) {
                Text(current?.uri?.lastPathSegment ?: "No folder selected", style = MaterialTheme.typography.bodySmall)
                Text(notice, style = MaterialTheme.typography.bodySmall)
                Row {
                    TextButton(onClick = {
                        if (current != null && current != root) {
                            current = DocumentFile.fromTreeUri(this@MainActivity, root!!.uri) ?: root
                            refresh()
                            selected.clear()
                        }
                    }) { Text("Up") }
                    TextButton(onClick = {
                        if (current != null) {
                            commands = emptyList()
                            plugins.filter { it.enabled }.forEach { plugin ->
                                activeRuntime?.destroy()
                                activeRuntime = PluginRuntime(this@MainActivity).also { runtime ->
                                    runtime.load(plugin, selected.toList(), current!!) { found ->
                                        runOnUiThread { commands = found; if (found.isEmpty()) notice = "Plugin registered no commands" }
                                    }
                                }
                            }
                        }
                    }) { Text("Load plugin commands") }
                }
                if (selected.isNotEmpty()) Text("Selected: ${selected.size}")
                LazyColumn(Modifier.weight(1f)) {
                    items(entries, key = { it.uri.toString() }) { file ->
                        val uri = file.uri
                        val checked = selected.contains(uri)
                        Row(Modifier.fillMaxWidth().clickable {
                            if (file.isDirectory) { current = file; selected.clear(); refresh() }
                            else if (checked) selected.remove(uri) else selected.add(uri)
                        }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (!file.isDirectory) Checkbox(checked, onCheckedChange = { if (it) selected.add(uri) else selected.remove(uri) })
                            else Text("📁", Modifier.padding(horizontal = 12.dp))
                            Column {
                                Text(file.name ?: "(unnamed)")
                                Text(if (file.isDirectory) "Folder" else "File", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        HorizontalDivider()
                    }
                }
                commands.forEach { command ->
                    Button(onClick = { activeRuntime?.run(command.id) }, modifier = Modifier.fillMaxWidth()) { Text(command.label) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Button(enabled = selected.isNotEmpty() && current != null, onClick = {
                        val plugin = plugins.firstOrNull { it.enabled } ?: run {
                            notice = "Import and enable the sample plugin"
                            return@Button
                        }
                        activeRuntime?.destroy()
                        activeRuntime = PluginRuntime(this@MainActivity).also { runtime ->
                            runtime.load(plugin, selected.toList(), current!!) { found ->
                                runOnUiThread {
                                    commands = found
                                    if (found.isEmpty()) notice = "Plugin registered no commands"
                                }
                            }
                        }
                    }) { Text("Archive / Extract") }
                }
            }
        }
    }
}
