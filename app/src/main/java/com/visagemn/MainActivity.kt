package com.visagemn

import android.content.Context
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

private enum class SortMode(val label: String) {
    NAME("Name"), TYPE("Type"), SIZE("Size"), MODIFIED("Last modified")
}

private enum class TransferAction { COPY, MOVE }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { VisageApp() } }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable private fun VisageApp() {
        val store = remember { PluginStore(this) }
        val navigationPrefs = remember { getSharedPreferences("navigation", Context.MODE_PRIVATE) }
        val favoritesPrefs = remember { getSharedPreferences("favorites", Context.MODE_PRIVATE) }
        var root by remember {
            mutableStateOf(
                navigationPrefs.getString("root_uri", null)?.let { savedUri ->
                    runCatching { DocumentFile.fromTreeUri(this, Uri.parse(savedUri)) }.getOrNull()
                }
            )
        }
        var current by remember { mutableStateOf(root) }
        var entries by remember { mutableStateOf(root?.listFiles()?.toList().orEmpty()) }
        val selected = remember { mutableStateListOf<Uri>() }
        var favoriteUris by remember {
            mutableStateOf(favoritesPrefs.getStringSet("uris", emptySet()).orEmpty().toSet())
        }
        var favoritesOnly by remember { mutableStateOf(false) }
        var plugins by remember { mutableStateOf(store.list()) }
        var commands by remember { mutableStateOf<List<PluginCommand>>(emptyList()) }
        var activeRuntime by remember { mutableStateOf<PluginRuntime?>(null) }
        var notice by remember { mutableStateOf(if (root == null) "Choose a folder to get started" else "Folder restored") }
        var showSettings by remember { mutableStateOf(false) }
        var searchQuery by remember { mutableStateOf("") }
        var sortMode by remember { mutableStateOf(SortMode.NAME) }
        var showSortMenu by remember { mutableStateOf(false) }
        var showDeleteConfirmation by remember { mutableStateOf(false) }
        var showRenameDialog by remember { mutableStateOf(false) }
        var renameValue by remember { mutableStateOf("") }
        var transferAction by remember { mutableStateOf<TransferAction?>(null) }
        var transferSelection by remember { mutableStateOf<List<Uri>>(emptyList()) }

        fun refresh() {
            entries = current?.listFiles()?.toList().orEmpty()
            selected.retainAll(entries.map { it.uri }.toSet())
        }

        fun toggleFavorite(uri: Uri) {
            val key = uri.toString()
            val updated = if (key in favoriteUris) favoriteUris - key else favoriteUris + key
            favoriteUris = updated
            favoritesPrefs.edit().putStringSet("uris", updated).apply()
        }

        fun deleteRecursively(file: DocumentFile) {
            if (file.isDirectory) file.listFiles().forEach(::deleteRecursively)
            check(file.delete()) { "Could not delete ${file.name ?: "item"}" }
        }

        val visibleEntries = entries
            .filter { it.name.orEmpty().contains(searchQuery.trim(), ignoreCase = true) }
            .filter { !favoritesOnly || it.uri.toString() in favoriteUris }
            .sortedWith(
                when (sortMode) {
                    SortMode.NAME -> compareBy<DocumentFile>({ !it.isDirectory }, { it.name?.lowercase().orEmpty() })
                    SortMode.TYPE -> compareBy<DocumentFile>(
                        { !it.isDirectory },
                        { if (it.isDirectory) "" else it.type.orEmpty().lowercase() },
                        { it.name?.lowercase().orEmpty() }
                    )
                    SortMode.SIZE -> compareBy<DocumentFile>(
                        { !it.isDirectory },
                        { if (it.isDirectory) 0L else it.length() },
                        { it.name?.lowercase().orEmpty() }
                    )
                    SortMode.MODIFIED -> compareBy<DocumentFile>(
                        { !it.isDirectory }, { -it.lastModified() }, { it.name?.lowercase().orEmpty() }
                    )
                }
            )

        val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                runCatching {
                    contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                    root = DocumentFile.fromTreeUri(this, uri)
                    current = root
                    navigationPrefs.edit().putString("root_uri", uri.toString()).apply()
                    selected.clear()
                    favoritesOnly = false
                    refresh()
                    notice = "Folder opened"
                }.onFailure { notice = it.message ?: "Could not open folder" }
            }
        }
        val transferPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            val action = transferAction
            transferAction = null
            if (uri != null && action != null) {
                runCatching {
                    contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                    val destination = DocumentFile.fromTreeUri(this, uri) ?: error("Could not access destination folder")
                    SafFileOperations(this).copyOrMove(transferSelection, destination, action == TransferAction.MOVE)
                }.onSuccess { notice = it; selected.clear(); refresh() }
                    .onFailure { notice = it.message ?: "File transfer failed"; refresh() }
            }
            transferSelection = emptyList()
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
                onDismissRequest = { showSettings = false }, title = { Text("Plugins") },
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

        if (showRenameDialog) {
            AlertDialog(
                onDismissRequest = { showRenameDialog = false }, title = { Text("Rename item") },
                text = {
                    OutlinedTextField(
                        value = renameValue, onValueChange = { renameValue = it },
                        label = { Text("New name") }, singleLine = true
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val file = entries.firstOrNull { it.uri == selected.singleOrNull() }
                        runCatching {
                            require(renameValue.isNotBlank() && renameValue != "." && renameValue != "..") { "Enter a valid name" }
                            require('/' !in renameValue && '\\' !in renameValue) { "Names cannot contain path separators" }
                            require(current?.findFile(renameValue)?.uri == null || current?.findFile(renameValue)?.uri == file?.uri) {
                                "An item with that name already exists"
                            }
                            check(file?.renameTo(renameValue) == true) { "Could not rename item" }
                        }.onSuccess {
                            selected.clear(); refresh(); notice = "Item renamed"; showRenameDialog = false
                        }.onFailure { notice = it.message ?: "Rename failed" }
                    }) { Text("Rename") }
                },
                dismissButton = { TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") } }
            )
        }

        if (showDeleteConfirmation) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirmation = false }, title = { Text("Delete selected items?") },
                text = { Text("This permanently deletes ${selected.size} selected item(s), including folder contents.") },
                confirmButton = {
                    TextButton(onClick = {
                        val files = entries.filter { it.uri in selected }
                        runCatching { files.forEach(::deleteRecursively) }
                            .onSuccess {
                                favoriteUris = favoriteUris - files.map { it.uri.toString() }.toSet()
                                favoritesPrefs.edit().putStringSet("uris", favoriteUris).apply()
                                selected.clear(); refresh(); notice = "Items deleted"
                            }
                            .onFailure { refresh(); notice = it.message ?: "Delete failed" }
                        showDeleteConfirmation = false
                    }) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { showDeleteConfirmation = false }) { Text("Cancel") } }
            )
        }

        Scaffold(topBar = {
            TopAppBar(title = { Text("VisageMN") }, actions = {
                TextButton(onClick = { showSettings = true }) { Text("Plugins") }
                TextButton(onClick = { folderPicker.launch(null) }) { Text("Folder") }
            })
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(12.dp)) {
                Text(current?.name ?: "No folder selected", style = MaterialTheme.typography.bodySmall)
                Text(notice, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = searchQuery, onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(), label = { Text("Search this folder") }, singleLine = true
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Sort:")
                    Box {
                        TextButton(onClick = { showSortMenu = true }) { Text(sortMode.label) }
                        DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                            SortMode.entries.forEach { mode ->
                                DropdownMenuItem(text = { Text(mode.label) }, onClick = { sortMode = mode; showSortMenu = false })
                            }
                        }
                    }
                    TextButton(onClick = { favoritesOnly = !favoritesOnly }) {
                        Text(if (favoritesOnly) "All items" else "★ Favorites")
                    }
                    Spacer(Modifier.weight(1f))
                    if (selected.isNotEmpty()) {
                        TextButton(onClick = {
                            val file = entries.firstOrNull { it.uri == selected.singleOrNull() }
                            renameValue = file?.name.orEmpty(); showRenameDialog = true
                        }, enabled = selected.size == 1) { Text("Rename") }
                        TextButton(onClick = { transferSelection = selected.toList(); transferAction = TransferAction.COPY; transferPicker.launch(null) }) {
                            Text("Copy to…")
                        }
                        TextButton(onClick = { transferSelection = selected.toList(); transferAction = TransferAction.MOVE; transferPicker.launch(null) }) {
                            Text("Move to…")
                        }
                        TextButton(onClick = { showDeleteConfirmation = true }) { Text("Delete") }
                    }
                }
                Row {
                    TextButton(onClick = {
                        if (current != null && current != root) { current = root; selected.clear(); refresh() }
                    }, enabled = current != null && current != root) { Text("Up") }
                    TextButton(onClick = {
                        if (current != null) {
                            commands = emptyList(); activeRuntime?.destroy(); activeRuntime = null
                            val enabledPlugins = plugins.filter { it.enabled }
                            if (enabledPlugins.isEmpty()) notice = "Enable a plugin first"
                            enabledPlugins.forEach { plugin ->
                                activeRuntime = PluginRuntime(this@MainActivity).also { runtime ->
                                    runtime.load(plugin, selected.toList(), current!!) { found ->
                                        runOnUiThread { commands = commands + found; if (commands.isEmpty()) notice = "Plugin registered no commands" }
                                    }
                                }
                            }
                        }
                    }) { Text("Load plugin commands") }
                }
                if (selected.isNotEmpty()) Text("Selected: ${selected.size}")
                LazyColumn(Modifier.weight(1f)) {
                    items(visibleEntries, key = { it.uri.toString() }) { file ->
                        val uri = file.uri
                        val checked = selected.contains(uri)
                        Row(Modifier.fillMaxWidth().clickable {
                            if (file.isDirectory) { current = file; selected.clear(); searchQuery = ""; favoritesOnly = false; refresh() }
                            else if (checked) selected.remove(uri) else selected.add(uri)
                        }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (!file.isDirectory) Checkbox(checked, onCheckedChange = { if (it) selected.add(uri) else selected.remove(uri) })
                            else Text("📁", Modifier.padding(horizontal = 12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(file.name ?: "(unnamed)")
                                Text(
                                    if (file.isDirectory) "Folder" else "${file.type ?: "File"} • ${file.length()} bytes",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            TextButton(onClick = { toggleFavorite(uri) }) {
                                Text(if (uri.toString() in favoriteUris) "★" else "☆")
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
                            notice = "Import and enable the sample plugin"; return@Button
                        }
                        activeRuntime?.destroy()
                        activeRuntime = PluginRuntime(this@MainActivity).also { runtime ->
                            runtime.load(plugin, selected.toList(), current!!) { found ->
                                runOnUiThread { commands = found; if (found.isEmpty()) notice = "Plugin registered no commands" }
                            }
                        }
                    }) { Text("Archive / Extract") }
                }
            }
        }
    }
}
