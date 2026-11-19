# 📱 Suzu Downloader

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android" />
  <img src="https://img.shields.io/badge/Language-Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Compose" />
  <img src="https://img.shields.io/badge/Min%20SDK-26%20(Android%208.0)-brightgreen?style=for-the-badge" alt="Min SDK" />
  <img src="https://img.shields.io/badge/License-GPLv3-blue.style=for-the-badge" alt="License GPLv3" />
</p>

> **The Invisible Android Downloader** — Pengunduh media serbaguna untuk Android tanpa iklan, tanpa pelacakan (*privacy-first*), hemat RAM & baterai, dan dirancang dengan filosofi *The Invisible App*.

---

## 🌟 Fitur Utama

- 🚀 **The Invisible App UX:**
  - **Quick Direct Reply Notification:** Tempel link dan mulai download langsung dari bilah notifikasi Android tanpa perlu membuka aplikasi.
  - **Android Share Sheet:** Cukup tekan tombol *Bagikan / Share* dari Instagram, TikTok, Facebook, atau X, pilih **Suzu Downloader**, dan unduhan langsung berjalan di latar belakang.
- ⚡ **Universal Multi-Threaded Engine (FDM / IDM style):** Akselerasi unduhan direct link menggunakan partisi chunk paralel (*segmented byte-range download*).
- 🎬 **Scraper Sosial Media Komprehensif:**
  - **TikTok:** Unduh video HD tanpa watermark dan dukung multi-foto mode Slideshow.
  - **Instagram:** Unduh Reels, Feed video, foto, dan multi-item Carousel.
  - **Facebook:** Ekstraksi video kualitas HD/SD otomatis.
  - **X (Twitter):** Unduh video dan foto beresolusi tinggi via syndication endpoint.
- 🎵 **Audio Extractor (Download Suara Saja):** Opsi mengunduh track audio (M4A/MP3) dari video atau musik latar TikTok/Reels menggunakan native `MediaExtractor` & `MediaMuxer` tanpa membebani ukuran aplikasi.
- 📂 **Two-Way Scoped Storage Sync:**
  - Auto-categorize: Video masuk ke `Movies/SuzuDownloader`, Gambar ke `Pictures/SuzuDownloader`, dan Audio ke `Music/SuzuDownloader`.
  - **Auto-Prune:** Riwayat yang filenya telah dihapus dari galeri luar otomatis dibersihkan.
  - **Auto-Restore:** File lama di storage yang pernah diunduh otomatis dipulihkan ke galeri riwayat aplikasi bahkan setelah install ulang.
- 🔄 **In-App Update Checker:** Pemeriksaan pembaruan versi APK baru langsung dari GitHub Releases.
- 🎨 **Material 3 Design:** Tampilan modern, bersih, responsif, dan mendukung tema Gelap / Terang adaptif sistem.

---

## 🛠️ Tech Stack & Arsitektur

- **Bahasa:** Kotlin (100% Native Android)
- **UI Framework:** Jetpack Compose (Material 3)
- **Arsitektur:** Clean Architecture + MVVM + UDF (Unidirectional Data Flow)
- **Manajemen Background Task:** Android Jetpack `WorkManager` (dengan constraint jaringan & automatic retry)
- **Database Lokal:** Android Jetpack `Room Database` (SQLite)
- **Penyimpanan Pengaturan:** Jetpack `DataStore Preferences`
- **Networking & Parser:** `OkHttp 4` (User-Agent rotater, connection pool, retry backoff) & `Jsoup`
- **Pemuatan Gambar:** `Coil 3`

---

## 📦 Prasyarat & Cara Build

### Prasyarat:
- **Android Studio:** Ladybug / Koala atau versi lebih baru
- **JDK:** OpenJDK 21
- **Android SDK:** Compile SDK 37, Min SDK 26 (Android 8.0 Oreo ke atas)

### Langkah Kompilasi:

1. **Clone repositori ini:**
   ```bash
   git clone https://github.com/{username}/SuzuDownloader.git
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

## 🛡️ Lisensi & Privasi

Proyek ini dilisensikan di bawah **GNU General Public License v3.0 (GPLv3)**. Lihat file [LICENSE](LICENSE) untuk detail lengkap. Bebas iklan, bebas pelacakan analitik pihak ketiga, dan 100% transparan open-source.
