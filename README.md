# VisageMN

VisageMN is an Android file manager starter built with Kotlin and Jetpack Compose. It uses Android's Storage Access Framework (SAF) so users explicitly choose the folder the app can browse and modify.

## Current features

- Browse a user-selected folder and navigate into subfolders.
- Select files and folders.
- Import `.plugin` or `.zip` plugin packages and enable/disable them.
- Run JavaScript plugin commands in an Android WebView runtime with a small `Visage` bridge.
- Demonstration archive plugin: create ZIP archives and extract ZIP files in the selected folder.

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

## Permissions and limits

The app only sees the folder selected by the user through SAF. Plugins run in WebView JavaScript, have no Node.js or direct file-system API, and can request only the documented host operations on the user's current selection. WebView is not a security boundary for untrusted code; only import plugins you trust.
