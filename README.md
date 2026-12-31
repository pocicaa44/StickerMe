<div align="center">

<img src="assets/logo.svg" alt="StickerMe Logo" width="112" height="112" />

# StickerMe

**Open-source WhatsApp sticker maker for Android. No account, no login, offline-first, and lightweight.**

<p>
  <a href="https://github.com/pocicaa44/StickerMe/releases/latest">
    <img src="https://img.shields.io/github/v/release/pocicaa44/StickerMe?style=flat-square&color=25D366" alt="Latest Release" />
  </a>
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 7.0+" />
  <img src="https://img.shields.io/badge/Kotlin-Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin Compose" />
  <img src="https://img.shields.io/badge/Rust-JNI-DEA584?style=flat-square&logo=rust&logoColor=111319" alt="Rust JNI" />
  <img src="https://img.shields.io/badge/License-MIT-blue?style=flat-square" alt="License MIT" />
</p>

<p>
  <a href="https://github.com/pocicaa44/StickerMe/releases/latest"><strong>Download APK</strong></a> ·
  <a href="#why-stickerme">Why StickerMe</a> ·
  <a href="#features">Features</a> ·
  <a href="#tech-stack">Tech Stack</a> ·
  <a href="#build-from-source">Build</a>
</p>

</div>

---

## Why StickerMe

- **No account or login.** Open the app and make stickers immediately.
- **100% offline.** Media processing, audio trimming, and WebP encoding run locally on your device. No servers, no uploads, no tracking.
- **Open-source.** Inspect the code, build it yourself, or contribute.
- **Lightweight.** Critical image and WebP work runs in a small stripped Rust native library (`libsticker_core.so`, `arm64-v8a` & `armeabi-v7a`).

## Features

- **Regular & animated stickers:** Create static (`512×512`, ≤ 100 KB) and animated (`512×512`, ≤ 500 KB) WebP stickers.
- **Mixed packs:** Combine image and video stickers in one pack (up to 30 stickers per pack, per WhatsApp's limit). Static stickers are adapted automatically on export.
- **1:1 crop & center snapping:** Pan, zoom, and align images or videos with visual snap guides and strict 1:1 edge clipping.
- **Video & audio trimmer:** Pick source videos or audio up to 30 minutes (zero-copy `content://` access) and trim clips up to 10 seconds with a windowed filmstrip and waveform scrubber.
- **Custom audio in both editors:** Attach `.m4a` AAC-LC audio sidecars (≤ 256 KB, ≤ 10,000 ms) to regular or animated stickers. Sticker tiles default to muted (`VolumeOff`) and toggle cleanly during playback.
- **Text overlay & custom fonts:** Single-line unwrapped text (manual newlines only), clean 1:1 overflow clipping matching `512×512` export, drag-to-delete, and `.ttf`/`.otf` font import with live preview in Settings and the editor.
- **Direct WhatsApp export:** Implements the official `StickerContentProvider` contract with automatic `96×96` tray icon generation and validation.
- **Settings, themes & languages:** Material 3 theming (`System` / `Light` / `Dark`), instant language switching (`System` / `English` / `Bahasa Indonesia`), storage usage + cache cleaner, and one-tap data reset.

## Tech Stack

- **Android UI:** Kotlin, Jetpack Compose, Material 3, Coil 3, Media3 ExoPlayer
- **Native Core (`sticker_core/`):** Rust + `libwebp` over JNI (`opt-level = 3`, LTO, stripped, 16 KB ELF page-size aligned)
- **Min / Target SDK:** Android 7.0 (API 24) / API 36

## Download & Build

### Download
Grab **`stickerme-app-release.apk`** from the [latest GitHub Release](https://github.com/pocicaa44/StickerMe/releases/latest) and install it on Android 7.0+.

> **Note:** Release APKs are currently signed with the project's default debug keystore (`app/build.gradle.kts`).

### Build from source
```powershell
# 1. Test & build Rust native libraries (--release)
cd sticker_core
cargo test --release
.\build-android.ps1 -Profile release

# 2. Run JVM unit tests & build release APK
cd ..
.\gradlew.bat testDebugUnitTest assembleRelease
```

## License

MIT License — see [LICENSE](LICENSE).
