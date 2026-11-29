# VisageMN development plan

## First usable version
- [x] Kotlin + Jetpack Compose Android project scaffold.
- [x] SAF-based directory browsing and selection.
- [x] Importable JavaScript plugin packages with enable/disable controls.
- [x] Archive/extract host operations and sample plugin.
- [ ] Add file copy, move, rename, delete, search, sorting, and favorites.
- [ ] Add plugin lifecycle, stronger validation, tests, and localized UI.

## Design
Plugins declare a small command menu in `plugin.json` and implement command handlers in JavaScript. The app supplies a `Visage` JavaScript bridge. File operations remain host-provided and limited to the currently selected SAF items and folder. Plugin packages are stored in the app's private files directory.
