# Plugin author guide

## Package layout

Create a ZIP archive with a `plugin.json` at its root and a JavaScript entry file. Rename the ZIP to `.plugin` if you want a clearer extension.

```text
my-plugin.plugin
├── plugin.json
└── main.js
```

Manifest example:

```json
{
  "id": "example.archive",
  "name": "Archive tools",
  "version": "1.0.0",
  "main": "main.js",
  "permissions": ["files.archive", "files.extract"]
}
```

`id` contains only letters, digits, dots, underscores, and hyphens. `main` must point to a JavaScript file included in the archive. Import limits apply to package size and script count.

## JavaScript API

The app evaluates `main.js` in a WebView with no Node.js APIs, no file/content access, and navigation/network requests blocked. The host exposes only documented bridge methods. Archive operations require the matching permission in the manifest and are scoped to the user's selected SAF items and open folder.

```js
Visage.registerCommand({
  id: "archive",
  label: "Archive selected files",
  run: function () {
    Visage.archiveSelected();
  }
});
```

Available host calls:

- `Visage.registerCommand({id, label, run})` — add a command button.
- `Visage.archiveSelected()` — ZIP currently selected files into the current folder. Requires `files.archive`.
- `Visage.extractSelected()` — extract one selected ZIP into a new subfolder. Requires `files.extract`.
- `Visage.log(message)` — show a short status message.

The current archive operation supports selected files (not folders); extraction rejects unsafe paths, limits entries and total uncompressed output, and removes partial extraction output on failure. Import only plugins you trust: plugin JavaScript is active code and can invoke any host methods that its declared permissions allow.

## Import and test

1. Package `plugin.json` and `main.js` at the archive root.
2. In VisageMN, choose **Plugins → Import plugin archive**.
3. Enable the plugin in the plugin list.
4. Open a folder, select file(s), load plugin commands, then run a command.
