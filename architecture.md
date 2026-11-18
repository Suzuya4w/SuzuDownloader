# 📱 Project: Android All-in-One Downloader (The Invisible App)

## 📌 1. Ringkasan Proyek

Aplikasi pengunduh media sosial (Instagram, TikTok, X, dll) untuk Android yang dirancang dengan filosofi "The Invisible App". Alih-alih memaksa pengguna membuka aplikasi setiap kali ingin mengunduh, aplikasi ini hidup di latar belakang melalui OS Share Intent dan Notifikasi Pintas (Direct Reply).

**Tujuan Utama:**

* UX yang sangat minim friksi (tanpa bolak-balik aplikasi).
* Ukuran aplikasi sangat kecil (< 5MB) dan hemat RAM/Baterai.
* Bebas dari iklan dan pelacakan (Privacy-First / Open Source).
* **Dukungan Multi-bahasa (Localization):** Mendukung Bahasa Inggris (Default) dan Bahasa Indonesia.

## 🛠️ 2. Tech Stack (Spesifikasi Teknis)

Mempertimbangkan kebutuhan akses mendalam ke sistem operasi Android, aplikasi ini dibangun menggunakan ekosistem Native murni.

* **Bahasa Pemrograman:** Kotlin (100% Native Android).
* **UI Framework:** Jetpack Compose.
* **Arsitektur Konkurensi:** Kotlin Coroutines & Flow.
* **Manajemen Unduhan:** Android `DownloadManager` API atau `WorkManager`.
* **HTML Parser / Scraper:** `Jsoup` (ekstrak DOM) atau `Retrofit`/`OkHttp` (API call).
* **Penyimpanan Data Lokal:** Room Database (SQLite).
* **Manajemen Media:** `MediaStore` API.
* **Lokalisasi (i18n):** `res/values/strings.xml` (EN) dan `res/values-id/strings.xml` (ID).

## 🔄 3. User Flow (Alur Pengguna)

### A. Jalur Utama: Notifikasi Pintas (Direct Reply)

1. Pengguna menyalin tautan (Copy Link) dari aplikasi media sosial.
2. Pengguna menarik panel notifikasi Android.
3. Mengetuk tombol **"Tempel & Unduh"** pada *Persistent Notification* aplikasi.
4. OS Android memunculkan kolom input teks. Pengguna melakukan *paste* dan *send*.
5. Unduhan berjalan di latar belakang.

### B. Jalur Alternatif: Android Share Intent

1. Pengguna melihat postingan di media sosial, lalu mengetuk tombol **Share / Bagikan**.
2. Memilih ikon aplikasi ini dari daftar *Share Sheet* Android.
3. Aplikasi menangkap *URL intent*, otomatis tertutup (atau hanya muncul *Toast* transparan), dan unduhan langsung berjalan di latar belakang.

### C. Jalur Dalam Aplikasi (Dashboard)

1. Pengguna membuka aplikasi secara manual.
2. Melakukan *paste* tautan pada kolom pencarian/FAB.
3. Halaman utama berfungsi sebagai Galeri Riwayat (History Hub).

## 🔔 4. Spesifikasi UI & Notifikasi (Notification Architecture)

Sistem menggunakan **Notification Grouping** untuk menangani unduhan paralel.

* **Notifikasi Induk (IDLE):** *Persistent*. Aksi: `[ 📋 Paste Link ]`.
* **Notifikasi Anak (ACTIVE):** *Progress bar* berjalan. Aksi: `[ ⏹️ Cancel ]`.
* **Notifikasi Sukses (COMPLETED):** *Swipeable*. Aksi: `[ ▶️ Open ]` atau `[ 🔗 Share ]`.

## 🛡️ 5. Izin Android (Permissions)

Daftar izin yang wajib ditambahkan ke dalam `AndroidManifest.xml`:

* `android.permission.INTERNET`
* `android.permission.POST_NOTIFICATIONS` (Wajib Android 13+)
* `android.permission.READ_MEDIA_VIDEO` & `READ_MEDIA_IMAGES` (Wajib Android 13+)
* `android.permission.WRITE_EXTERNAL_STORAGE` (Untuk Android 9 kebawah)

## ⚠️ 6. Edge Cases & Error Handling (Skenario Gagal)

* **Tautan Private / Invalid:** Tidak memunculkan *Progress Bar*. Munculkan Toast pendek: *"Gagal: Akun Private atau Tautan Tidak Valid"*.
* **Koneksi Terputus:** Status notifikasi menjadi "Paused". `WorkManager` akan otomatis melanjutkan (*resume*) saat internet kembali menyala.

## 🎨 7. Struktur Antarmuka (Jetpack Compose UI)

Aplikasi didesain menggunakan **Material Design 3** dengan dukungan *Dark Mode* adaptif.

### 7.1. Layar Utama (`HomeScreen.kt`)

Berfungsi sebagai History Hub (Galeri Unduhan).

* **TopAppBar:** Menampilkan Title aplikasi dan Ikon ⚙️ (Settings) di kanan.
* **Header / Input Area:** TextField dengan desain *Search Bar* membulat. Digunakan sebagai *fallback* input manual.
* **Content Area:** Menggunakan `LazyVerticalGrid` (2 kolom).
  * **Card Item:** Menampilkan `AsyncImage` (Coil) untuk *thumbnail*.
  * Di pojok kanan atas kartu, terdapat ikon platform (IG/X/TikTok).
  * Jika daftar kosong (Empty State), tampilkan ilustrasi minimalis dan teks panduan.

### 7.2. Layar Pengaturan (`SettingsScreen.kt`)

Menggunakan struktur `LazyColumn` yang terbagi dalam beberapa *Section*:

* **Background Service:** `Switch` (Toggle) untuk menghidupkan/mematikan "Notifikasi Siaga".
* **Storage Preferences:** Teks yang menampilkan *path* unduhan saat ini (contoh: `Pictures/SuzuDownloader`).
* **Theme:** Dropdown atau *Radio Button* (Light / Dark / System Default).
* **Clear History:** Tombol teks merah untuk "Hapus Semua Riwayat".

## 🧠 8. Skema Logika Scraper (Scraper Engine)

Logika ekstraksi URL menggunakan **Strategy Pattern** agar mudah diskalakan jika ada penambahan platform baru.

### 8.1. Alur Eksekusi (URL Processing)

1. **Input Diterima:** URL masuk dari Notifikasi atau Share Intent.
2. **URL Router:** Fungsi `detectPlatform(url: String)` menggunakan *Regex* untuk mengenali domain asal (`instagram.com`, `tiktok.com`, `x.com`, dll).
3. **Scraper Interface:** Mengarahkan ke kelas spesifik (misal: `InstagramScraper`, `TikTokScraper`).
4. **Data Extraction:** Scraper mengekstrak URL *raw media* (mp4/jpg) dengan `Jsoup` atau via endpoint API anonim/publik.
5. **Output Model:** Mengembalikan objek data seragam (`MediaItem`).

### 8.2. Struktur Model Data (`MediaItem.kt`)

Mendukung unduhan tunggal maupun *batch* (Carousel/Slide) dari satu URL postingan.

```kotlin
data class MediaItem(
    val title: String,              // Nama file acak / Judul Postingan
    val downloadUrls: List<String>, // List URL direct (.mp4 atau .jpg). Menggunakan List untuk antisipasi post Carousel/Slide IG atau TikTok.
    val isVideo: Boolean,           // True jika mayoritas video
    val sourcePlatform: String      // "Instagram", "TikTok", "X"
)
```

## 💾 9. Struktur Database (Room & MediaStore)

Aplikasi memisahkan penyimpanan Metadata (History) dengan penyimpanan File Fisik.

### 9.1. Room Database (`DownloadHistoryEntity`)

Penyimpanan SQLite ringan untuk menampilkan riwayat di `HomeScreen`.

* `id` (Primary Key, Auto-generate)
* `fileName` (Nama unik file, misal: `Suzu_IG_12345.mp4`)
* `platform` (Sumber sosmed)
* `thumbnailUri` (Path lokal untuk menampilkan gambar di history)
* `timestamp` (Waktu file diunduh)

### 9.2. File Management (`MediaStore` API)

* File fisik **tidak** disimpan di dalam folder rahasia aplikasi.
* File di-inject langsung ke memori publik menggunakan `MediaStore.Images.Media` dan `MediaStore.Video.Media`.
* **Kelebihan:** File otomatis muncul di Galeri bawaan HP atau Google Photos pengguna secara rapi di bawah album "Suzu Downloader".

## 🏗️ 10. Arsitektur Presentasi & State Management

Aplikasi menggunakan pola arsitektur **MVVM (Model-View-ViewModel)** yang direkomendasikan Google untuk Jetpack Compose, dipadukan dengan *Unidirectional Data Flow (UDF)*.

* **ViewModel (`HomeViewModel`):** Mengambil data riwayat dari Room Database (`DownloadHistoryEntity`) menggunakan `Flow`.
* **State Management:** Menggunakan `StateFlow` untuk merepresentasikan *UI State* (Loading, Success, Empty, Error).
* **Side Effects:** Menggunakan `SharedFlow` atau `LaunchedEffect` untuk menampilkan notifikasi UI sekali jalan seperti *Toast* atau *Snackbar* (misal: "Riwayat berhasil dihapus").

```kotlin
// Contoh sederhana representasi UI State
sealed class HomeUiState {
    object Loading : HomeUiState()
    object Empty : HomeUiState()
    data class Success(val history: List<DownloadHistoryEntity>) : HomeUiState()
}
```

## 📊 11. Diagram Alur Sistem (Share Intent Flow)

```mermaid
sequenceDiagram
    participant U as User
    participant OS as Android OS
    participant A as Invisible App (Background)
    participant S as Scraper Engine
    participant W as WorkManager (Download)

    U->>OS: Tap "Share" di TikTok/IG
    OS->>A: Kirim URL via Share Intent
    A->>OS: Tampilkan Toast "Memproses..." & Tutup UI
    A->>S: Deteksi Platform & Ekstrak URL
    S-->>A: Return `MediaItem` (Direct .mp4)
    A->>W: Enqueue Download Task
    W->>OS: Munculkan Notifikasi Progress Bar
    W-->>U: File masuk ke Galeri (MediaStore) & Notifikasi Sukses
```

## 🌐 12. Spesifikasi Networking & Strategi Anti-Bot

Mengingat aplikasi ini melakukan ekstraksi data (scraping) dari platform media sosial yang memiliki proteksi ketat, lapisan jaringan (Network Layer) harus dikonfigurasi secara khusus.

* **HTTP Client Utama:** `OkHttp3`. Digunakan sebagai mesin utama untuk semua *request* jaringan karena kemampuannya dalam memanipulasi *request* secara interaktif.
* **REST API Wrapper (Opsional):** `Retrofit2` dengan *converter* Moshi/Gson (jika platform menyediakan endpoint API publik/anonim).
* **HTML Parser:** `Jsoup` (berjalan di atas respon OkHttp).

### 12.1. OkHttp Interceptors (Bypass Proteksi)
Untuk mencegah IP pengguna diblokir (Shadowban/Rate Limit) oleh platform, `OkHttpClient` akan dilengkapi dengan beberapa *Interceptor*:

1. **User-Agent Randomizer:** Merotasi *User-Agent* pada setiap *request* agar tidak terdeteksi sebagai bot (meniru *browser* Chrome/Firefox dari PC atau Mobile).
2. **Cookie Manager:** Menyimpan *session cookie* sementara jika platform mensyaratkan token *guest* untuk memuat halaman.
3. **Retry & Timeout Policy:** Mengatur *timeout* dinamis (misal: 15-30 detik) dan mekanisme *retry* otomatis jika koneksi *drop* saat proses *scraping*.

## 🚀 13. Build System & CI/CD Pipeline

Untuk memastikan kualitas kode dan memudahkan distribusi APK kepada pengguna akhir (terutama karena aplikasi ini menargetkan rilis di luar Play Store / Open Source), proyek ini menggunakan sistem build modern:

* **Build Script:** Menggunakan **Kotlin DSL** (`build.gradle.kts`) dan *Version Catalogs* (`libs.versions.toml`) untuk manajemen dependensi yang tersentralisasi dan rapi.
* **Continuous Integration (CI):** Menggunakan **GitHub Actions**.
  * **Alur Kerja (Workflow):** Setiap kali ada *push* atau *Pull Request* ke *branch* `main`, GitHub Actions akan otomatis menjalankan *Linting*, *Unit Test* (untuk logika Scraper), dan memastikan proyek bisa di-*build* tanpa *error*.
* **Continuous Deployment (CD) / Release:** 
  * Saat *tag* versi baru dibuat (misal: `v1.0.0`), GitHub Actions akan otomatis melakukan kompilasi APK (Release mode), membuat *SHA-256 checksum* untuk keamanan, dan merilisnya ke halaman **GitHub Releases**.