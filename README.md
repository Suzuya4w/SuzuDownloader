# 📱 Suzu Downloader

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%20(64--bit)-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android 64-bit" />
  <img src="https://img.shields.io/badge/Language-Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Compose" />
  <img src="https://img.shields.io/badge/Min%20SDK-26%20(Android%208.0)-brightgreen?style=for-the-badge" alt="Min SDK" />
  <img src="https://img.shields.io/badge/License-GPLv3-blue?style=for-the-badge" alt="License GPLv3" />
</p>

> **The Invisible Android Downloader** — Pengunduh media serbaguna untuk Android tanpa iklan, tanpa pelacakan (*privacy-first*), mendukung streaming arsip & pemutar media bawaan, dan dirancang dengan filosofi *The Invisible App*.

---

## 🌟 Fitur Utama

- 🚀 **The Invisible App & First-Launch UX:**
  - **Quick Direct Reply Notification & Quick Settings Tile:** Tempel tautan dan mulai unduhan langsung dari bilah notifikasi atau Quick Settings tanpa membuka aplikasi.
  - **Android Share Sheet:** Bagikan URL dari aplikasi lain langsung ke **Suzu Downloader** untuk diproses di latar belakang.
  - **Signature Intro Overlay (`SignatureIntroOverlay`):** Animasi tanda tangan sekali tampil (`suzuya4w`) dengan efek *shimmer* & penundaan dialog izin runtime sampai intro selesai.
- ⚡ **Multi-Engine Downloader:**
  - **Universal Multi-Threaded HTTP Range Engine:** Akselerasi segmen paralel dengan checkpoint resume persisten (`.suzu_meta`), pembatasan thread CDN sosial, paralelisasi chunk kecil (`256 KB`) khusus YouTube (`googlevideo.com`) anti-throttling, serta **Speed Limiter**.
  - **Native HLS (`.m3u8`) & DASH (`.mpd`) Engines:** Mendukung fMP4 (`init.mp4`), dekripsi segmen `AES-128`, dan muxing audio terpisah via native Android `MediaExtractor` & `MediaMuxer` (`AudioExtractor`, termasuk remux *lossless* WebM-Opus ➔ Ogg-Opus `.opus`/`.ogg` di Android 10+ dengan fallback AAC `.m4a`).
  - **Dual-Network Acceleration (Eksperimental):** Pengunduhan segmen paralel melalui Wi-Fi dan seluler.
- 🎬 **Scraper Multi-Platform (14+ Platform):**
  - **YouTube:** Ekstraksi on-device via `NewPipeExtractor`, pemilihan kualitas progresif vs DASH, serta fallback instance **Cobalt** & **Invidious** (termasuk dukungan URL & API Key kustom di Pengaturan).
  - **Sosial & Media Lain:** Instagram, TikTok (video no-watermark & slideshow foto), X (Twitter), Facebook, Reddit (video DASH + galeri), Pinterest, Threads, Bluesky, SoundCloud, Bandcamp, Twitch, Dailymotion, Vimeo, serta Direct Link / File Hoster (seperti Google Drive).
- 🌐 **In-App Browser, Media Sniffer & Brave Adblock Engine:**
  - Peramban mini multi-tab dengan detektor stream media otomatis (*Sniffer*).
  - Pemblokiran iklan & skrip kosmetik berkinerja tinggi berbasis Rust (`adblock` crate via `suzu-adblock-jni`) dengan pembaruan filter berkala (EasyList, uBlock Filters, ABPindo).
- ▶️ **In-App Media Player, Watch Queue & Smart Music Radio:**
  - Pemutar video/audio terintegrasi berbasis **Jetpack Media3 (ExoPlayer)** + **NextLib FFmpeg** dengan pemutaran latar belakang (`PlaybackService`), **Audio Mini-Player** di layar utama, dukungan cover art (`MediaMetadataRetriever`), kontrol gesture, kecepatan putar, **Daftar Antrian Tonton** (*Watch Queue*), serta pemulihan stream otomatis saat jaringan berpindah (`Wi-Fi ↔ Seluler`) + penghentian otomatis saat aplikasi ditutup.
  - **Smart Music & Radio (`MusicHubScreen`):** Hub musik terpadu dengan **3 tema Now Playing** (*Spotlight*, *CD Jewel Case* berputar dengan *star spindle hub*, dan *Compact*), **Spotlight Focus modal**, judul berjalan (*marquee*), dan **Spektrum Audio Real-Time 24-Band (Goertzel DSP)** dengan efek *bass-kick surge* tanpa izin mikrofon. Mendukung mode pencarian ganda **YouTube Music (Studio)** vs **YouTube (Umum)** tanpa login, **Bulk Paste** fleksibel + impor langsung **URL Playlist/Channel YouTube**, kurasi radio hybrid **Deezer (ISRC) + MusicBrainz + ListenBrainz Labs**, kontrol antrean **Up Next** (*Play Next*, *Shuffle*, *Repeat Off/All/One/Selected Songs* dengan hitungan `1×`/`2×`/`3×`/`∞`, *drag-and-drop* dengan *edge auto-scroll*, *auto-focus* lagu aktif), pemutaran offline otomatis, serta daftar **Blokir Artis** & **Playlist Tersimpan** lokal.
  - **Remote & Local ZIP/RAR Streaming:** Putar video di dalam arsip `.zip` maupun `.rar` jarak jauh tanpa mengunduh seluruh arsip (mode Store `-m0` pure Kotlin + fallback kompresi `-m1`–`-m5`/solid via `suzu-rar-jni` berbasis `libarchive`).
- 🔒 **Privasi & Keamanan:**
  - **Brankas Pribadi (Vault):** Penyimpanan file privat tersembunyi di luar galeri publik dengan proteksi biometrik (`androidx.biometric`).
  - **Isolasi Sesi Login (`:auth`):** WebView login cookies berjalan di proses terpisah (`android:process=":auth"`) untuk mengisolasi cookie & memori Chromium dari proses utama.
  - **Jaringan & Enkripsi:** Dukungan **DNS-over-HTTPS (DoH)** (Cloudflare, Google, Quad9, Custom), Proxy **HTTP / SOCKS5 (Tor/Orbot)**, serta enkripsi kredensial & cookie memakai Android Keystore AES-GCM (`SecureCryptoHelper`).
- 📂 **Two-Way Scoped Storage Sync & Penjadwalan:**
  - Kategorisasi otomatis (`Movies/SuzuDownloader`, `Pictures/SuzuDownloader`, `Music/SuzuDownloader`, `Download/SuzuDownloader`) atau folder SAF kustom, auto-prune/auto-restore, backup/restore riwayat JSON, dan penjadwalan unduhan berbasis `WorkManager` + `AlarmManager`.
- 🔄 **In-App Update Checker:** Pengecekan rilis terbaru dari GitHub Releases (`Suzuya4w/SuzuDownloader`) beserta verifikasi checksum SHA-256.
- 🌐 **Lokalisasi:** Bahasa Inggris (`values`) dan Bahasa Indonesia (`values-in` & `values-id`).

---

## 🛠️ Tech Stack & Arsitektur

- **Bahasa:** Kotlin (Android Native) + Rust (`suzu-adblock-jni`) + C (`suzu-rar-jni`)
- **UI Framework:** Jetpack Compose (Material 3)
- **Arsitektur:** MVVM + UDF + Manual DI (`AppContainer`)
- **Target ABI:** 64-bit (`arm64-v8a`, `x86_64`) via `ndk.abiFilters`
- **Background & Queue:** `WorkManager` (`QueueOrchestrator`, `DownloadWorker`) & `AlarmManager`
- **Database & Preferensi:** `Room` (v6 dengan migrasi skema) & `DataStore Preferences`
- **Networking & Parsing:** `OkHttp 4` (DoH, Proxy, User-Agent/Retry interceptors), `Jsoup`, `NewPipeExtractor`
- **Media & Gambar:** `Jetpack Media3`, `NextLib Media3Ext (FFmpeg)`, `Coil 2`

---

## 📦 Prasyarat & Cara Build

### Prasyarat Aplikasi Android:
- **Android Studio:** Ladybug / Koala atau versi lebih baru
- **JDK:** OpenJDK 21
- **Android SDK:** Compile SDK 37, Min SDK 26 (Android 8.0 Oreo ke atas), perangkat/emulator 64-bit (`arm64-v8a` atau `x86_64`)

### Langkah Kompilasi:

1. **Clone repositori ini:**
   ```bash
   git clone https://github.com/Suzuya4w/SuzuDownloader.git
   cd SuzuDownloader
   ```

2. **Jalankan Unit Test:**
   ```bash
   ./gradlew testDebugUnitTest
   ```

3. **Build APK Debug:**
   ```bash
   ./gradlew assembleDebug
   ```
   *File APK keluaran:* `app/build/outputs/apk/debug/app-debug.apk`

4. **Build APK Release:**
   ```bash
   ./gradlew assembleRelease
   ```
   *File APK keluaran:* `app/build/outputs/apk/release/app-release.apk`

---

## ⚙️ Build Modul Native JNI (Opsional)

Binary pre-built `libsuzu_adblock_jni.so` dan `libsuzu_rar_jni.so` untuk `arm64-v8a` dan `x86_64` sudah tersedia langsung di `app/src/main/jniLibs/`, sehingga build Gradle normal tidak memerlukan toolchain Rust atau NDK.

Jika Anda memodifikasi kode native dan ingin mengompilasi ulang `.so`:

1. **`suzu-adblock-jni` (Rust):**
   - Membutuhkan Rust toolchain (`aarch64-linux-android`, `x86_64-linux-android`), `cargo-ndk`, dan Android NDK.
   ```bash
   cd suzu-adblock-jni
   cargo ndk -t arm64-v8a -t x86_64 -o ../app/src/main/jniLibs build --release
   ```

2. **`suzu-rar-jni` (C / `libarchive`):**
   - Membutuhkan Android NDK dan source `libarchive-3.8.11` di `suzu-rar-jni/third_party/libarchive-3.8.11` (lihat konfigurasi path NDK di `suzu-rar-jni/build-android.ps1`).
   ```powershell
   .\suzu-rar-jni\build-android.ps1
   ```

---

## 🛡️ Lisensi & Privasi

Proyek ini dilisensikan di bawah **GNU General Public License v3.0 (GPLv3)**. Lihat file [LICENSE](LICENSE) untuk detail lengkap. Bebas iklan, bebas pelacakan analitik pihak ketiga, dan 100% open-source.
