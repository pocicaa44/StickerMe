# Product Requirements Document (PRD)

**Nama Proyek:** StickerMe

**Platform:** Android (Native)

**Arsitektur:** Local-First (Kotlin + Jetpack Compose & Rust Core)

**Status:** Draft v1.0

## 1. Latar Belakang & Pernyataan Masalah

### 1.1 Masalah (Problem Statement)

* Pembuatan stiker secara langsung di aplikasi WhatsApp masih dilakukan secara manual, satu per satu, dan memiliki opsi kustomisasi yang sangat terbatas.

* Alternatif yang umum digunakan saat ini adalah Bot WhatsApp. Namun, banyak bot yang bersifat berbayar, memiliki batasan kuota harian, bergantung pada koneksi internet/server pihak ketiga, serta menimbulkan kekhawatiran privasi karena media harus diunggah ke server eksternal.

### 1.2 Solusi (Solution)

Membangun aplikasi pembuat stiker WhatsApp berbasis Android yang berjalan sepenuhnya secara **lokal (offline-first)**, **gratis**, dan **tanpa perlu akun**. Aplikasi ini memberikan kebebasan penuh kepada pengguna untuk membuat, mengedit, mengelompokkan stiker ke dalam *pack*, serta mengekspornya langsung ke WhatsApp—termasuk dukungan untuk stiker statis, stiker bergerak (video), dan stiker audio (*Sound Stickers*).

## 2. Prinsip Utama Produk

1. **Local-First & Privasi Terjaga:** Seluruh pemrosesan media (potong, konversi, render teks, *trimming*) dan penyimpanan database dilakukan 100% di penyimpanan lokal perangkat tanpa server atau *cloud*.

2. **Tanpa Akun & Gratis:** Pengguna dapat langsung menggunakan seluruh fitur begitu aplikasi dibuka.

3. **Performa Tinggi:** Memisahkan beban kerja berat (pemrosesan video/gambar) ke *engine* berbasis **Rust** agar tetap ringan dan cepat.

4. **UI/UX Modern & Ekspresif:** Menggunakan **Material Design 3 (Material You / Expressive)** dengan warna dinamis dan animasi yang mulus.

## 3. Arsitektur & Tech Stack

### 3.1 Frontend / UI Layer

* **Bahasa:** Kotlin

* **UI Toolkit:** Jetpack Compose dengan Material Design 3 (Material You).

* **Rendering Teks & Gambar (Android Native Graphics):**

  * `Canvas API` — Menggambar lapisan teks ke atas media gambar.

  * `TextPaint` — Mengatur warna teks, jenis font, ketebalan (*stroke/weight*), *outline*, *shadow*, dan jarak antar huruf (*letter spacing*).

  * `Typeface` — Mengelola jenis font bawaan maupun font kustom yang diimpor pengguna.

  * `StaticLayout` — Menangani tata letak teks *multiline* (banyak baris) secara otomatis.

  * `Bitmap` — Menyimpan hasil akhir rendering gambar sebelum diproses lebih lanjut.

* **Preview Media:** ExoPlayer (Media3) untuk pratinjau video dan audio di dalam editor.

* **Penyimpanan Lokal:** Room Database / JSON Metadata lokal + Internal App Storage untuk file stiker dan font kustom.

### 3.2 Core Processing Layer (Backend Lokal)

* **Bahasa:** Rust

* **Bridge (Jembatan Kotlin ↔ Rust):** **UniFFI** (untuk menghasilkan *binding* Kotlin secara otomatis tanpa menulis JNI manual).

* **Fungsi Rust Core:**

  * Pemrosesan dan konversi gambar ke format WebP (menggunakan *crate* `image` / `webp`).

  * Pemotongan (*trimming*), *cropping*, penggabungan audio, dan kompresi video ke format stiker bergerak/audio (menggunakan *binding* FFmpeg di Rust).

  * Validasi ukuran file dan dimensi agar sesuai standar WhatsApp.

### 3.3 Integrasi WhatsApp

* **WhatsApp Sticker API:** Menggunakan `ContentProvider` resmi Android dan `Intent` untuk mendaftarkan *sticker pack* dan mengekspornya ke aplikasi WhatsApp.

## 4. Alur Pengguna (User Flow)

1. **Beranda (Home Screen):**

   * Saat aplikasi dibuka, tampilkan daftar semua stiker yang sudah dibuat, dikelompokkan per baris/bagian berdasarkan **Pack Name**.

   * Jika belum ada *pack*, tampilkan *empty state* yang menyarankan pengguna untuk membuat **Pack Name** pertama mereka sebelum membuat stiker.

   * Tersedia tombol aksi utama (FAB) untuk membuat stiker baru atau membuat *pack* baru.

2. **Pemilihan Media:**

   * Pengguna memilih media dari galeri lokal perangkat (Gambar atau Video).

   * Aplikasi mendeteksi tipe media secara otomatis dan mengarahkan pengguna ke mode Editor yang sesuai.

3. **Proses Editing:**

   * Pengguna melakukan *crop* (1:1), *trim* video (jika video), mengatur audio (opsional), dan menambahkan teks kustom.

   * Pengguna menyimpan stiker ke dalam *pack* yang dipilih.

4. **Ekspor ke WhatsApp:**

   * Pengguna menekan tombol **"Export to WhatsApp"** pada halaman detail *pack*.

   * Aplikasi memicu *Intent* ke WhatsApp untuk menambahkan *pack* tersebut.

## 5. Spesifikasi Fitur Utama

### 5.1 Manajemen Sticker Pack (CRUD)

* Membuat *pack* baru dengan **Pack Name** dan **Author Name** yang dapat dikustomisasi bebas.

* Mengelompokkan dan menampilkan koleksi stiker berdasarkan *pack*.

* Mengedit informasi *pack* (nama pack, nama author, ikon tray).

* Menambahkan, mengedit ulang, dan menghapus stiker di dalam *pack*.

### 5.2 Jenis Stiker yang Didukung

1. **Stiker Statis:** Dibuat dari file gambar (JPG, PNG, WebP).

2. **Stiker Bergerak (Animated):** Dibuat dari file video (MP4, WebM, GIF) tanpa audio.

3. **Stiker Audio (Sound Stickers):** Dibuat dari video dengan audio aktif, atau penggabungan gambar/video dengan trek audio.

### 5.3 Media Editor

* **Editor Gambar:**

  * Fitur potong (*Crop*) dengan rasio standar stiker **1:1** (persegi).

* **Editor Video:**

  * Fitur potong (*Crop*) rasio **1:1**.

  * Fitur *Trim* durasi video dengan batas **maksimal 1 menit (60 detik)**.

  * **Toggle "Gunakan Audio":** Sakelar untuk mengaktifkan atau menonaktifkan suara pada stiker video (untuk menghasilkan Stiker Audio atau Stiker Bergerak bisu).

### 5.4 Editor Teks & Manajemen Font

* **Kustomisasi Teks:**

  * Input teks *multiline* (menggunakan `StaticLayout`).

  * Pemilihan jenis font (`Typeface`).

  * Pengaturan ketebalan font (*Bold/Weight*).

  * Pengaturan **Outline** (ketebalan garis tepi dan warna outline).

  * Pengaturan warna teks (*Font Color*).

  * Pengaturan bayangan (*Shadow*).

  * Pengaturan jarak antar huruf (*Letter Spacing*).

  * Posisi dan skala teks dapat digeser/diatur di atas kanvas sebelum dirender ke `Bitmap`.

* **Manajemen Font:**

  * Font bawaan: *Sans Serif* / default sistem Kotlin Android.

  * **Impor Font Kustom:** Menu **"Add Font"** terletak di menu titik tiga (*overflow menu*) pada pojok kanan atas layar editor. Pengguna dapat mengimpor file font (`.ttf` / `.otf`) dari penyimpanan perangkat untuk langsung digunakan.

## 6. Spesifikasi Teknis Media (Standar WhatsApp)

* **Dimensi Stiker:** `512 x 512` piksel.

* **Ikon Tray Pack:** `96 x 96` piksel (PNG/WebP, < 50 KB).

* **Jumlah Stiker per Pack:** Minimal 3 stiker, maksimal 30 stiker per *pack* (sesuai syarat WhatsApp).

* **Durasi Video/Audio:** Maksimal 1 menit (60 detik) (dikompresi oleh Rust Core agar memenuhi batas ukuran file WhatsApp).

## 7. Persyaratan Non-Fungsional & Lingkungan Pengembangan

* **Offline Capability:** 100% fitur pembuatan dan manajemen stiker berjalan tanpa internet. Koneksi internet hanya opsional/dibutuhkan oleh aplikasi WhatsApp saat sinkronisasi tertentu jika diperlukan.

* **Ringan untuk Dikembangkan (DevEx):** Proyek harus dapat dikompilasi menggunakan *Command-Line Tools* (Android SDK CLI, NDK, Gradle, Cargo/Rustup) tanpa ketergantungan mutlak pada Android Studio (kompatibel penuh dengan VS Code / Zed dan AI Agent).

* **Modularitas Rust Core:** API yang diekspos melalui UniFFI harus bersih dan terisolasi agar mudah diuji dan siap diintegrasikan dengan fitur lanjutan di masa depan.

## 8. Roadmap Pengembangan (Bertahap)

* **Fase 1: Fondasi & Setup (MVP Core)**

  * Setup proyek Gradle + Kotlin (Jetpack Compose Material 3) + Rust Workspace dengan UniFFI.

  * Implementasi manajemen *Pack* lokal dan integrasi `ContentProvider` WhatsApp.

* **Fase 2: Stiker Statis & Editor Teks**

  * Fitur pilih gambar, *crop* 1:1, dan konversi WebP via Rust.

  * Implementasi Editor Teks (`Canvas`, `TextPaint`, `Typeface`, `StaticLayout`, `Bitmap`) + fitur impor font ("Add Font").

* **Fase 3: Stiker Bergerak & Stiker Audio**

  * Integrasi FFmpeg di Rust Core untuk *trimming* video (maks 1 menit / 60 detik) dan kompresi.

  * Implementasi toggle "Gunakan Audio" dan *preview* menggunakan ExoPlayer.

* **Fase 4: Polish & Optimasi**

  * Penyempurnaan animasi Material 3 Expressive, penanganan *error* ukuran file, dan optimasi memori.