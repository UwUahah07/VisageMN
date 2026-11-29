# Plugin author guide

## Package layout

Create a ZIP archive with a `plugin.json` at its root and a JavaScript entry file. Rename the ZIP to `.plugin` if you want a clearer extension.

```text
my-plugin.plugin
├── plugin.json
└── main.js
```

`plugin.json` example:

```json
{
  "id": "example.archive",
  "name": "Archive tools",
  "version": "1.0.0",
  "main": "main.js"
}
```

The `id` must contain only letters, digits, dots, underscores, and hyphens. The `main` path must point to a JavaScript file included in the archive.

## JavaScript API

The app evaluates `main.js` in a WebView with no Node.js APIs and a small `Visage` API:

```js
Visage.registerCommand({
  id: "archive",
  label: "Archive / extract",
  run: function () {
    // Use the currently selected file(s); ZIP files are extracted by the demo plugin.
    Visage.archiveSelected();
  }
});
```

Available host calls:

- `Visage.registerCommand({id, label, run})` — add a button for the command.
- `Visage.archiveSelected()` — ZIP currently selected files into the current folder.
- `Visage.extractSelected()` — extract one selected ZIP into a new subfolder.
- `Visage.log(message)` — show a short status message.

The host currently rejects folder inputs for archiving and requires one ZIP for extraction. Operations use SAF URIs and the folder the user opened in the file manager. The sample command detects a selected `.zip` name and chooses extraction; otherwise it archives.

## Import and test

1. Package `plugin.json` and `main.js` at the archive root.
2. In VisageMN, choose **Plugins → Import plugin archive**.
3. Enable the plugin in the plugin list.
4. Open a folder, select file(s), and tap **Archive / Extract** (or load plugin commands and tap its command).

Only install plugins you trust. WebView JavaScript has no Node.js access, but a plugin can invoke the host operations exposed above on the user's current selection.
