# Changelog

All notable changes to **StickerMe** are documented here.

## [1.0.0] - 2026-12-31

### Added
- **Settings screen:** Theme switcher (`System` / `Light` / `Dark`) with synced edge-to-edge system bars, instant language switcher (`System` / `English` / `Bahasa Indonesia`), custom font manager (`.ttf`/`.otf` import, typeface preview, delete), storage usage summary with cache cleaner, and **Delete all data** reset confirmation.
- **Custom audio & trimmer:** `audio/*` picker (up to 30 min source, 10 s output) with waveform scrubber in both Regular and Animated editors, plus 3-way audio selector (`Original` / `Muted` / `Custom`) in Video Editor.
- **Modular `EditorToolsDock`:** Unified `TRIM` / `TEXT` / `AUDIO` / `EMOJI` dock placed directly under the 1:1 preview.
- **Localization:** Full English (default) and Indonesian (`values-in`) parity (`272/272` keys).
- **Storage hygiene:** Automatic startup orphan/temp file sweeper and `StorageHygiene` utilities.
- **Mixed packs & adaptive icon:** Combine static and animated stickers in one pack (up to 30 stickers per pack, verified against WhatsApp), plus Dynamic Material Dark adaptive icon.

### Improved
- **Typography & copy:** Added M3 Expressive `Type.kt` with tabular numerals, dark-mode launch background (`values-night/styles.xml`), Light Mode chrome in Video Editor, and tightened UI copy across EN/ID.
- **Performance & size:** Disabled redundant Coil disk cache for local files, switched to per-sticker cache keys, fixed N+1 JSON parses in `StickerContentProvider`, removed unused dependencies and dead `DejaVuSans.ttf`, and cleaned `.tmp` artifacts in `finally`.
- **Settings persistence:** Preserved Settings and Pack Detail routes across Theme and Language recreation.

### Fixed
- **1:1 text overflow clipping:** Clipped overflowing text cleanly at the 1:1 active box edge in both editors (no auto-wrap, exact `512×512` WYSIWYG parity).
- **Audio icon state:** Defaulted sticker audio tiles to muted (`VolumeOff`), switching to `VolumeUp` while playing and resetting automatically when stopped or ended.
- **Custom font import:** Validated font bytes before rename (`.tmp` fix), invalidated typeface cache, and fixed text-layer Undo snackbar and `importFontHint` mapping.
- **WhatsApp pack limit:** Kept `MAX_STICKERS_PER_PACK = 30` (WhatsApp `2.26.49.97` rejects 31+ stickers with `handleStickerPackPreviewResult/failed`).
- **Export validation dialog:** Simplified the export failure dialog when a pack has fewer than 3 stickers (`Export failed` / `Add at least 3 stickers to export.` and `Ekspor gagal` / `Buat minimal 3 stiker untuk mengekspor.`).
