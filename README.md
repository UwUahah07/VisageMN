# VisageMN

VisageMN is an Android file manager starter built with Kotlin and Jetpack Compose. It uses Android's Storage Access Framework (SAF) so users explicitly choose folders the app can browse and modify.

## Current features

- Browse a user-selected folder and navigate into subfolders; the root folder is restored on relaunch when its SAF permission remains available.
- Select files, search the current folder, and sort entries by name, MIME type, size, or modification time.
- Mark files and folders as favorites, persist favorites across launches, and filter the current folder to show only favorites.
- Copy, cut, and paste selected files and folders inside the manager. Folder contents are copied recursively; cut items are removed only after copying succeeds.
- Rename one selected item and recursively delete selected items after confirmation.
- Import `.plugin` or `.zip` plugin packages and enable/disable them.
- Run JavaScript plugin commands in a WebView runtime with a documented, permission-checked host bridge.
- Demonstration archive plugin: create ZIP archives and extract ZIP files in the selected folder.
- ZIP extraction rejects traversal paths, caps entry count and total expanded size, and cleans partial output on failure.

## Storage access

VisageMN uses Android's Storage Access Framework. The system folder picker asks the user to grant read/write access to the selected folder and its contents, including media files stored there. The clipboard only works inside the manager. Broad `READ_MEDIA_*` or all-files permissions are not requested: user-granted SAF access is scoped to the chosen folder and is sufficient for these operations.

## Build

Open this repository in Android Studio (Giraffe or newer), let Gradle sync, and run the `app` configuration on Android 7.0 (API 24) or newer. The project uses the Android Gradle Plugin and downloads dependencies from Google Maven and Maven Central.

## Plugin format

A plugin is a ZIP archive renamed to `.plugin` (or kept as `.zip`) containing `plugin.json` and the JavaScript file named by `main`:

```text
archive.plugin
├── plugin.json
└── main.js
```

See [PLUGINS.md](PLUGINS.md) and the sample under `sample-plugin/` for the manifest, JavaScript API, and packaging instructions.

## Plugin security

The app only sees folders selected by the user through SAF. Plugins have no Node.js or direct file-system API. Archive operations are explicitly granted with `files.archive` and `files.extract` permissions and apply to the user's current selection. WebView is not a security boundary for untrusted code; only import plugins you trust.
