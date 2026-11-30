# VisageMN development plan

## First usable version
- [x] Kotlin + Jetpack Compose Android project scaffold.
- [x] SAF-based directory browsing, navigation, and file selection.
- [x] Importable JavaScript plugin packages with enable/disable controls.
- [x] Archive/extract host operations and sample plugin.
- [x] Search within the open folder and sort by name, type, size, or modified time.
- [x] Rename and recursively delete selected items with confirmation.
- [ ] Add copy, move, favorites, plugin lifecycle improvements, automated tests, and localized UI.

## Design
Plugins declare a small command menu in `plugin.json` and implement command handlers in JavaScript. The app supplies a `Visage` JavaScript bridge. File operations remain host-provided and limited to the folder selected by the user through Android's Storage Access Framework.
