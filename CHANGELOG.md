# Changelog

All notable changes to **StickerMe** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added
- **Localization (English default + Indonesian):** Full `239`-key string catalog in `values/strings.xml` (English default) and `values-in/strings.xml` (Indonesian 1:1 mirror), `res/xml/locales_config.xml`, `android:localeConfig`, and an in-app Language Switcher (`System Default` / `English` / `Bahasa Indonesia`) powered by `AppCompatActivity` + `AppCompatDelegate.setApplicationLocales`.
- **Custom Audio & `AudioTrimmerBar` in Both Editors:** Added `audio/*` picker (`<= 30 minutes`, rejected cleanly above `1,800,000 ms` with localized alert) and reusable `AudioTrimmerBar` (`500 ms .. 10,000 ms`, real waveform extraction on `Dispatchers.IO`, windowed `30s` timeline + overview jump scrubber for audio `> 60s`, Play/Pause URI preview, Replace/Remove).
  - **Regular (Image) Editor:** Attaches trimmed `.m4a` sidecar (`<= 256 KB`, `div_ceil <= 10,000 ms`, no `edts`/`elst`) while keeping `isAnimated = false`, compatible with both static+audio and Mixed Pack WhatsApp export.
  - **Animated (Video) Editor:** Added 3-way audio source selector (`Original Audio` / `Muted` / `Custom Audio`) with single-source playback routing (`exoPlayer.volume = 0f` when `Muted`/`Custom`) and zero-copy save extraction.
- **Modular `EditorToolsDock`:** Added extensible `EditorToolsDock` (`EditorToolId { TRIM, TEXT, AUDIO, EMOJI }`, ready for future `DRAW`/`FILTER` tools) placed directly `8.dp` beneath the top-anchored `1:1` preview in both `Regular` and `Animated` editors.
- **Audio & Overflow Regression Tests:** Added unit tests for `validateAudioDuration`, audio trim clamping, multichannel PCM downmixing (`>2ch`), waveform normalization (`DurationValidatorTest`, `DurationMathTest`), and `512×512` overflowing overlay/edge-alpha cropping in Rust (`sticker_core/src/lib.rs`).

### Changed
- **Simplified Pills Up FAB Menu:** Reduced from 3 options to **2 options** (`Regular` & `Animated`) on both Home and Pack Detail; moved the standalone `New Pack` action into Home TopAppBar.
- **Text Editor (No Auto-Wrap / Allow Overflow):** Removed the `0.92 * canvas` wrap constraint in `StickerTextRenderer` so enlarged text only wraps on explicit `\n` newlines, and removed `clipRect` in `InteractiveTextOverlay` preview so text freely overflows the `1:1` box while cropping cleanly to `512×512` on export.
- **Editor 360dp Layout Polish:** Top-anchored the `1:1` preview to eliminate the black gap above `EditorToolsDock`, prevented `"Animated Sticker"` TopAppBar ellipsis, tightened the 3 audio-mode pills for comfortable horizontal breathing room, and updated `pack_need_more_stickers` grammar (`"Add %1$d more to export to WhatsApp."`).
- **Pack Name Validation Helper:** Added `PackNameError` + `StickerRepository.validatePackNameError` for localized UI feedback while keeping `validatePackName` backward-compatible.

### Fixed
- **Sticker Content Clipping vs Rounded Border:** Added `CompositingStrategy.Offscreen` rounded clipping (`clipShape`) in `AnimatedStickerPreview` and concentric inner corner radii across grid cells (`8→7.dp`), tray thumbnails (`8→7.dp`), and the enlarged preview modal (`12→8.dp`) so no sharp 90° edges protrude past rounded borders.
- **Floating ("Ngawang") Text Input Above Keyboard:** Added `android:windowSoftInputMode="adjustResize"` in `AndroidManifest.xml`, removed duplicate `.navigationBarsPadding()` / `.imePadding()` inside `Scaffold` `innerPadding`, and applied `WindowInsets.ime.exclude(WindowInsets.navigationBars)` on `TextCustomizationPanel` for flush `0 px` keyboard docking.
- **Multichannel Audio Downmix Safety:** Fixed `> 2`-channel PCM stride handling in `StickerAudioProcessor.transcodeToAacM4a` via `downmixPcmToStereoOrMono`.
- **Lint & String Hygiene:** Fixed `WrongConstant` (API 29+ `LineBreaker` guard) in `StickerTextRenderer.kt`, `NonObservableLocale` in `TextCustomizationPanel.kt`, and removed `14` unused string resources across both `values/` and `values-in/`.

### Removed
- Removed the separate `Audio Sticker` (`AUDIO_STICKER` / `fab_audio_sticker`) shortcut pill from `PillsUpFabMenu` and its unused handler branch in `MainActivity.kt` (audio is now integrated into both editors).

### Verified
- `cargo test --release` (`sticker_core/`): **14/14 passed** (existing `--release` `.so` libraries unchanged & verified: `arm64-v8a` & `armeabi-v7a`, stripped, `0x4000` aligned, `9/9` JNI symbols)
- `./gradlew testDebugUnitTest`: **59/59 passed**
- `./gradlew assembleDebug`: succeeded (`app-debug.apk`, `30,928,756 B`)
- Live E2E QA on Xiaomi Redmi 9C (Android 13): EN/ID switching, 2-pill FAB, 4× corner clipping zoom, flush IME & single-line text overflow, `30m10s` audio rejection, `90s` windowed `AudioTrimmerBar`, `Animated + Custom Audio`, top-anchored `EditorToolsDock`, Mixed Pack WhatsApp export accepted, `0` StickerMe logcat errors.

## [1.0.0] - 2026-12-31

### Added
- **Mixed Packs (Image + Video):** Combined static and animated stickers in one pack with lossless RIFF adaptation (`wa_anim_cache`, `2 × 500 ms` `ANMF`, `flags=0x02`) for WhatsApp export compliance.
- **Edit Pack Name:** Reactive rename dialog (`1..128` chars), immutable pack identifier, persistent storage, and automatic `image_data_version` bump.
- **Dynamic Material Dark Adaptive Icon:** Android 12+ Material You dark background (`values-v31`), crisp white peeling-sticker vector foreground (`D = 54 dp`), Android 13+ `<monochrome>` themed icon, and supersampled legacy fallback PNGs (`mdpi`–`xxxhdpi`).
- **30-Minute Source Video Support:** Expanded picker limit to `1,800,000 ms` with zero-copy `Context/Uri` fast seek, `30s` windowed filmstrip timeline, overview jump scrubber, `15s` nudge buttons, and `MM:SS.s` timestamps (output stickers remain `<= 10.0s`).
- **README & Brand Asset:** Updated `README.md` and added `assets/logo.svg`.

### Changed
- **Refined 1:1 Grid & Shapes:** Edge-to-edge `1:1` sticker tiles (`8.dp`), restrained Material 3 Expressive corner radii (`6/8/12/14/16.dp`), and preserved Pills Up FAB Menu.
- **Performance & Rust Release Optimizations:** Switched `sticker_core` release profile to `opt-level = 3`, parallel `std::thread::scope` crop/resize/composite, binary-search WebP encoding (`5.25×` host speedup), single-pass `MediaCodec` frame extraction, filmstrip `16 MB` LRU cache, Coil 3 bounded caching & sizing, and deferred `graphicsLayer`/draw reads (`gfxinfo` legacy janky `36.39% → 9.39%`, GPU P99 `4,950 → 12 ms`, Total PSS `181 → 147 MB`).

### Fixed
- **AAC-LC `10,008 ms` Overshoot Bug:** Capped AAC frame counts via `computeMaxAacFrames`, removed `+50 ms` transcode overshoot, and verified `mvhd` duration with exact `divCeilMs` (`<= 10,000 ms`).
- **WhatsApp 1-Frame `ANMF` Collapse:** Added identical-frame fast-path and `anmf_count >= 2` enforcement in Rust (`22,351 → 1,130 ms` on static clips, `19.8×` faster).
