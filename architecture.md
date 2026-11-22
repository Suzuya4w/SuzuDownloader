# 📱 Project: Android All-in-One Downloader (The Invisible App)

## 📌 1. Ringkasan Proyek

Aplikasi pengunduh serbaguna (*All-in-One Downloader*) untuk Android yang dirancang dengan filosofi "The Invisible App". Aplikasi ini mendukung pengunduhan dari **Media Sosial (Instagram, TikTok, X, dll)** melalui mesin scraper, serta pengunduhan cepat **Direct Link / Tautan Langsung Universal** menggunakan mesin akselerasi multi-thread (*chunked segmented download* mirip Free Download Manager / IDM).

Alih-alih memaksa pengguna membuka aplikasi setiap kali ingin mengunduh, aplikasi ini hidup di latar belakang melalui OS Share Intent dan Notifikasi Pintas (Direct Reply).

**Tujuan Utama:**

* UX yang sangat minim friksi (tanpa bolak-balik aplikasi).
* Dua mode unduhan: **Sosmed Scraper** (ekstraksi otomatis) dan **Universal Multi-Threaded Direct Link** (akselerasi chunk paralel).
* Kepatuhan penuh Android Modern (Android 10+ Scoped Storage & Staging Cache).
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
* `android.permission.READ_MEDIA_VIDEO`, `READ_MEDIA_IMAGES` & `READ_MEDIA_AUDIO` (Wajib Android 13+)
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

## 🧠 8. Skema Logika Ekstraksi & Mesin Pengunduh (Engine Architecture)

Aplikasi memiliki dua mesin pengunduh utama: **Scraper Engine** (untuk konten media sosial) dan **Universal Multi-Threaded Segmented Engine** (untuk tautan langsung / direct link file).

### 8.1. Alur Eksekusi (URL Processing & Routing)

1. **Input Diterima:** URL masuk dari Notifikasi Pintas (Direct Reply), Share Intent, atau Input Manual.
2. **URL Router (`PlatformDetector`):** Memeriksa URL menggunakan *Regex*:
   - Jika domain berasal dari **Instagram, Facebook, TikTok, X, YouTube, Reddit, atau Pinterest**: Diarahkan ke **Scraper Engine**.
   - Jika berupa tautan file langsung (`.mp4`, `.zip`, `.pdf`, `.apk`, Google Drive direct, server umum, dll): Langsung diarahkan ke **Multi-Threaded Segmented Engine**.
3. **Scraper Interface (Sosmed):** Kelas spesifik (`InstagramScraper`, `FacebookScraper`, `TikTokScraper`, `XScraper`, `YouTubeScraper`, `RedditScraper`, `PinterestScraper`) mengekstrak URL *raw media* menggunakan `Jsoup`, API endpoint, atau parser internal.
4. **Output Model:** Menghasilkan objek data seragam (`MediaItem`).

### 8.2. Struktur Model Data (`MediaItem.kt`)

Mendukung unduhan tunggal maupun *batch* (Carousel/Slide) dari satu URL postingan atau unduhan file langsung.

```kotlin
data class MediaItem(
    val title: String,              // Nama file unik / Judul Postingan / Nama file direct
    val downloadUrls: List<String>, // List URL direct (.mp4, .jpg, atau direct file link)
    val isVideo: Boolean,           // True jika video, False jika gambar/dokumen
    val sourcePlatform: String      // "Instagram", "TikTok", "X", "DirectLink"
)
```

### 8.3. Universal Multi-Threaded Segmented Download Engine (HTTP Range)

Untuk pengunduhan direct link berkecepatan tinggi mirip Free Download Manager (FDM) atau IDM:

1. **Capability Check (HTTP HEAD Request):**
   - Mengirim request `HEAD` ringan untuk membaca header:
     - `Accept-Ranges: bytes` (Apakah server mendukung pemotongan byte?)
     - `Content-Length` (Berapa total ukuran file?)
2. **Dynamic Chunking & Concurrency:**
   - Jika didukung dan ukuran file memenuhi ambang batas (> 2MB), file dibagi menjadi beberapa *chunks* (segmen byte).
   - Setiap segmen diunduh secara paralel menggunakan Kotlin Coroutines & OkHttp dengan request header:
     `Range: bytes={startByte}-{endByte}`
3. **Kebijakan Batas Thread & Anti-Rate-Limit (Thread Budget Policy):**
   - **Tautan Direct / File Hosting Umum (Google Drive, Archive.org, Server Pribadi):** Menggunakan **4 hingga 8 thread/chunks** paralel untuk kecepatan maksimal.
   - **CDN Media Sosial (Instagram `cdninstagram.com`, TikTok `tiktokcdn.com`, X `twimg.com`):** Dibatasi maksimal **1 hingga 2 thread** saja (atau single stream). Ini **krusial** untuk menghindari pemblokiran IP, proteksi anti-DDoS, dan respon `HTTP 429 (Too Many Requests)` atau `HTTP 403 (Forbidden)` akibat kedaluwarsanya token CDN.
4. **Fallback Dinamis:**
   - Jika server tidak mendukung `Range` (atau memakai chunked transfer encoding), engine otomatis beralih ke mode unduhan *Single-thread streaming* konvensional tanpa gagal.
5. **Dukungan Pause & Resume:**
   - Pengunduhan yang terputus di tengah jalan dapat dilanjutkan langsung dari posisi byte terakhir yang belum selesai.

## 💾 9. Struktur Database & Scoped Storage (Room & MediaStore)

Aplikasi memisahkan penyimpanan Metadata (History) dengan penyimpanan File Fisik, serta mematuhi penuh arsitektur **Scoped Storage** Android 10+ (API 29+).

### 9.1. Room Database (`DownloadHistoryEntity`)

Penyimpanan SQLite ringan untuk menampilkan riwayat di `HomeScreen`.

* `id` (Primary Key, Auto-generate)
* `fileName` (Nama unik file, misal: `Suzu_IG_12345.mp4` atau `Archive_Doc_01.zip`)
* `platform` (Sumber: Instagram, TikTok, X, DirectLink)
* `thumbnailUri` (Path lokal untuk menampilkan gambar di history)
* `mediaUri` (URI publik MediaStore)
* `isVideo` (Boolean)
* `timestamp` (Waktu file diunduh)

### 9.2. File Management & Scoped Storage Staging (`MediaStore` API)

> [!IMPORTANT]
> **Kepatuhan Scoped Storage (Android 10+):**
> Pada Android 10 ke atas, ruang publik (`Pictures/`, `Movies/`, `Download/`) hanya diakses melalui `content://` URI dan **tidak** mendukung instansiasi `RandomAccessFile` langsung. Jika dipaksakan, sistem operasi akan melempar `SecurityException` atau `FileNotFoundException`.

Oleh karena itu, aplikasi menggunakan **Alur Staging 3 Langkah**:

1. **Staging di App Private Storage (`context.externalCacheDir` / `cacheDir`):**
   - Seluruh segmen *chunk* diunduh dan digabungkan secara paralel menggunakan `RandomAccessFile` di dalam folder *cache privat* aplikasi. Direktori ini memiliki performa I/O tinggi dan bebas dari restriksi Scoped Storage.
2. **Finalisasi & Publish ke `MediaStore`:**
   - Setelah file 100% selesai dan terverifikasi utuh, file disalin (*stream copy*) ke penyimpanan publik menggunakan `MediaStore` via `ContentResolver.openOutputStream(uri)`.
   - Menggunakan flag `IS_PENDING = 1` selama penulisan, lalu diubah ke `0` saat selesai. File otomatis muncul rapi di galeri pengguna atau folder `Download`.
   - Menghindarkan munculnya file korup / setengah unduh di galeri pengguna jika unduhan terhenti di tengah jalan.
3. **Cleanup:**
   - File *temporary* di folder cache privat langsung dihapus setelah berhasil dipindahkan ke MediaStore.

## 🏗️ 10. Arsitektur Presentasi & State Management

Aplikasi menggunakan pola arsitektur **MVVM (Model-View-ViewModel)** yang direkomendasikan Google untuk Jetpack Compose, dipadukan dengan *Unidirectional Data Flow (UDF)*.

* **ViewModel (`HomeViewModel`):** Mengambil data riwayat dari Room Database (`DownloadHistoryEntity`) menggunakan `Flow`.
* **State Management:** Menggunakan `StateFlow` untuk merepresentasikan *UI State* (Loading, Success, Empty, Error).
* **Side Effects:** Menggunakan `SharedFlow` atau `LaunchedEffect` untuk menampilkan notifikasi UI sekali jalan seperti *Toast* atau *Snackbar* (misal: "Riwayat berhasil dihapus").

```kotlin
// Contoh representasi UI State
sealed interface HomeUiState {
    data object Loading : HomeUiState
    data object Empty : HomeUiState
    data class Success(val history: List<DownloadHistoryEntity>) : HomeUiState
}
```

## 📊 11. Diagram Alur Sistem Terpadu (Unified Architecture Flow)

```mermaid
sequenceDiagram
    participant U as Pengguna
    participant OS as Android OS
    participant A as Invisible Engine (Background)
    participant R as URL Router
    participant S as Scraper Engine
    participant M as Multi-Thread / Direct Engine
    participant C as App Cache (RandomAccessFile)
    participant MS as MediaStore (Public Gallery)

    U->>OS: Share link atau Direct Reply
    OS->>A: Kirim URL via Intent
    A->>OS: Toast "Memproses..." & Sembunyikan UI
    A->>R: Evaluasi URL
    
    alt URL Media Sosial (IG, TikTok, X)
        R->>S: Ekstrak direct raw media
        S-->>A: Return MediaItem (URL CDN)
        A->>M: Download dengan pembatasan thread (1-2 thread)
    else URL Direct Link / File Publik
        R->>M: Download multi-thread paralel (4-8 chunks)
    end

    M->>C: Tulis chunks via RandomAccessFile di App Cache
    C-->>M: File 100% lengkap & tervalidasi
    M->>MS: Stream copy ke MediaStore via ContentResolver
    M->>C: Hapus file temp di App Cache
    M-->>OS: Notifikasi Unduhan Selesai
    M-->>U: File siap diakses di Galeri / Downloads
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