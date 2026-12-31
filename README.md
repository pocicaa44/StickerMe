<div align="center">

<img src="assets/logo.svg" alt="StickerMe Logo" width="128" height="128" />

# StickerMe

**Pembuat stiker WhatsApp modern berbasis Kotlin Jetpack Compose & Rust NDK/FFI.**<br />
Buat stiker gambar statis, video animasi, suara (*audio sticker*), dan *mixed pack* dalam satu aplikasi ringan, tajam, dan siap ekspor langsung ke WhatsApp.

<p>
  <a href="https://github.com/pocicaa44/StickerMe/releases/tag/v1.0.0">
    <img src="https://img.shields.io/badge/Release-v1.0.0-25D366?style=for-the-badge&logo=github&logoColor=white" alt="Release v1.0.0" />
  </a>
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android 7.0+" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin Jetpack Compose" />
  <img src="https://img.shields.io/badge/Rust-NDK%20%2F%20FFI-DEA584?style=for-the-badge&logo=rust&logoColor=111319" alt="Rust NDK/FFI" />
</p>

<p>
  <a href="https://github.com/pocicaa44/StickerMe/releases/latest"><strong>Unduh APK Terbaru</strong></a> ·
  <a href="#-fitur-utama">Fitur Utama</a> ·
  <a href="#-arsitektur--performa">Arsitektur</a> ·
  <a href="#-cara-build-dari-source">Cara Build</a>
</p>

</div>

---

## ✨ Tentang StickerMe

**StickerMe** dirancang untuk membuat dan mengelola pack stiker WhatsApp langsung di perangkat Android tanpa server eksternal dan tanpa kompromi pada performa maupun kompatibilitas validator WhatsApp.

Seluruh pemrosesan media kritis — *crop*, *resize*, *alpha compositing*, *encoding* Static/Animated WebP, RIFF re-mux untuk pack campuran, dan validasi file — dijalankan di library native **Rust (`sticker_core`)** yang dikompilasi dalam mode `--release` (`opt-level = 3`, LTO, stripped, 16 KB page-size aligned).

---

## 🚀 Fitur Utama

| Fitur | Ringkasan |
| :--- | :--- |
| **Mixed Pack (Gambar + Video)** | Satu pack dapat berisi stiker **gambar statis** dan **video animasi** sekaligus. Saat diekspor ke WhatsApp, stiker statis otomatis diadaptasi secara *lossless* (RIFF re-mux `wa_anim_cache` 2×500 ms `ANMF`) agar lolos 100% validator WhatsApp tanpa mengubah file asli. |
| **Video Panjang hingga 30 Menit** | Pilih video hingga **30 menit** langsung dari `content://` URI (**zero-copy**, tanpa menyalin ratusan MB ke cache). Untuk video `> 60 detik`, trimmer otomatis beralih ke **windowed filmstrip `30s`** lengkap dengan *overview jump scrubber*, tombol geser `15s`, dan format waktu `MM:SS.s`. |
| **Audio Sticker (Sound Sticker)** | Sertakan audio langsung dari rentang potongan video (`.m4a` AAC-LC `<= 256 KB`, tanpa atom `edts`/`elst`). Batas jumlah frame AAC dikunci presisi secara matematis sehingga tidak pernah melewati batas `10,000 ms` WhatsApp. |
| **Editor Gambar & Video Lengkap** | Crop/pan/zoom presisi dengan *center snapping*, layer teks & emoji interaktif, kustomisasi gaya teks + impor font sendiri (`.ttf`/`.otf`), drag-to-delete, serta pratinjau transparan gelap tanpa bingkai putih. |
| **Edit Nama Pack Reaktif** | Ubah nama pack langsung dari kartu pack di Home maupun header/menu Pack Detail dengan validasi real-time (`1..128` karakter). `identifier` pack tetap *immutable*, `image_data_version` otomatis naik, dan langsung sinkron dengan `StickerContentProvider`. |
| **Ekspor Langsung ke WhatsApp** | Terintegrasi dengan protokol resmi `WhatsApp/stickers` (`StickerContentProvider`, validasi ukuran/dimensi/durasi, tray icon `96×96` WebP `< 50 KB`, dukungan 3–30 stiker per pack). |
| **Material 3 Expressive & Anti-Jank** | Grid stiker `1:1` presisi dengan sudut tegas proporsional (`6/8/12/14/16.dp`), *Dynamic Color*, **Pills Up FAB Menu**, Coil 3 *bounded cache* & *downsampling*, serta animasi/gestur berbasis `graphicsLayer`. |
| **Adaptive Icon Dynamic Material Dark** | Ikon adaptif Android 12+ (`values-v31`) yang mengikuti palet gelap sistem Material You, dukungan `<monochrome>` untuk Android 13+ *Themed Icons*, dan fallback PNG lengkap (`mdpi`–`xxxhdpi`). |

---

## ⚡ Arsitektur & Performa

```text
StickerMe/
├── app/                         # Aplikasi Android (Kotlin, Jetpack Compose, Material 3)
│   └── src/main/
│       ├── java/com/example/stickerme/
│       │   ├── data/            # StickerModels, StickerRepository, cache wa_anim_cache
│       │   ├── engine/          # VideoThumbnailExtractor (MediaCodec), StickerAudioProcessor, StickerTextRenderer
│       │   ├── native/          # Bridge JNI -> libsticker_core.so
│       │   ├── provider/        # StickerContentProvider (protokol resmi WhatsApp)
│       │   ├── ui/              # Home, Pack Detail, Image/Video Editor, Pills Up FAB Menu
│       │   └── utils/           # DurationValidator, WhatsAppExportValidator, WhatsAppExporter
│       ├── jniLibs/             # Native library Rust --release (arm64-v8a & armeabi-v7a)
│       └── res/                 # Adaptive icon (values-v31, monochrome, legacy mipmap-*)
├── sticker_core/                # Engine pemrosesan media & WebP (Rust + libwebp-sys)
│   ├── src/                     # crop.rs, webp_encode.rs, pipeline.rs, validators.rs, jni_bridge.rs, atomic.rs
│   └── build-android.ps1        # Skrip build NDK --release untuk kedua ABI
├── assets/logo.svg              # Logo vektor resmi untuk dokumentasi
└── gradle/libs.versions.toml    # Gradle Version Catalog
```

### Sorotan Optimasi Native & UI
- **Rust Animated WebP Encoder:** `opt-level = 3`, paralelisasi frame via `std::thread::scope`, resize `Triangle`, alpha compositing integer eksak, pencarian kualitas *binary search* `method = 2`, serta *fast-path* untuk frame identik (menjamin `>= 2` chunk `ANMF` agar tidak ditolak WhatsApp dan **~19.8× lebih cepat** pada klip statis).
- **Zero-Copy Video Pipeline:** `MediaExtractor` + hardware `MediaCodec` (`YUV_420_888`) langsung seek ke `startUs`, fallback aman ke `MediaMetadataRetriever`, dan filmstrip `LruCache 16 MB` (`getScaledFrameAtTime`).
- **Tersertifikasi Spesifikasi WhatsApp:**
  - Static WebP: `512×512`, `<= 100 KB`
  - Animated WebP: `512×512`, `<= 500 KB`, `>= 2` frame `ANMF`, tiap frame `>= 8 ms`, total durasi `<= 10,000 ms`
  - Tray icon: `96×96` WebP, `<= 50 KB`
  - Audio sidecar: `.m4a` AAC-LC `<= 256 KB`, total `mvhd` `ceil(duration) <= 10,000 ms`, tanpa `edts`/`elst`

---

## 📥 Instalasi

1. Buka halaman [Releases v1.0.0](https://github.com/pocicaa44/StickerMe/releases/tag/v1.0.0).
2. Unduh **`stickerme-app-release.apk`** (`~6.8 MB`, mendukung `arm64-v8a` dan `armeabi-v7a`).
3. Instal di perangkat Android **7.0 (API 24) atau lebih baru** (izinkan instalasi dari sumber tidak dikenal jika diminta).

> **Catatan:** Rilis `v1.0.0` saat ini ditandatangani menggunakan *debug keystore* bawaan konfigurasi proyek (`app/build.gradle.kts`).

---

## 🛠️ Cara Build dari Source

### Prasyarat
- **JDK 17+** & **Android SDK** (`compileSdk 37`, `targetSdk 36`, `minSdk 24`)
- **Android NDK** (`28.2.x` atau kompatibel) & **Rust** dengan target `aarch64-linux-android` dan `armv7-linux-androideabi` *(opsional jika memakai `.so` bawaan di `app/src/main/jniLibs/`)*

### 1. Build Library Native Rust (`--release`)
```powershell
cd sticker_core
cargo test --release
.\build-android.ps1 -Profile release
```

### 2. Test & Build APK
```powershell
# Unit tests JVM (54 tests)
.\gradlew.bat testDebugUnitTest

# Debug APK
.\gradlew.bat assembleDebug

# Release APK (R8 minified & resource-shrunk)
.\gradlew.bat assembleRelease
```

---

## 📄 Kontribusi & Lisensi

Issue dan pull request sangat dipersilakan untuk perbaikan bug maupun peningkatan fitur. Silakan sertakan hasil `cargo test --release` dan `.\gradlew.bat testDebugUnitTest` saat mengajukan perubahan.
