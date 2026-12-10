# 🗺️ Roadmap & Analisis Implementasi: Suzu Downloader

Dokumen ini berisi analisis kesenjangan (*gap analysis*) terhadap [architecture.md](architecture.md) serta peta jalan bertahap (*step-by-step phased roadmap*) dengan sistem *checkbox tracking*. Setiap kali satu fase selesai, centang kotak yang sesuai (`[x]`) dan lanjutkan ke fase berikutnya.

---

## 📊 1. Matriks Kesenjangan Arsitektur (Gap Analysis Matrix)

| Bagian `architecture.md` | Deskripsi Fitur / Komponen | Status Implementasi | Keterangan & Gap |
| :--- | :--- | :---: | :--- |
| **Sec 1 & 3: Invisible App** | Share Intent OS & Notifikasi Pintas (Direct Reply) | ✅ Selesai (100%) | `ShareHandlerActivity`, `DirectReplyReceiver`, dan `StandbyService` siap mewujudkan The Invisible App. |
| **Sec 2: Tech Stack** | Kotlin, Compose, Room, WorkManager, OkHttp, Jsoup, MediaStore | ✅ Selesai (100%) | Kotlin, Compose, Room, WorkManager, OkHttp, Jsoup, MediaStore telah siap dan terintegrasi penuh. |
| **Sec 4: Notification Architecture** | Grouping Notifikasi: Induk (IDLE), Anak (ACTIVE), Sukses (COMPLETED) | ✅ Selesai (100%) | Notification Grouping (`DownloadNotificationManager`) lengkap dengan Direct Reply & Action Buttons. |
| **Sec 5: Permissions** | `INTERNET`, `WAKE_LOCK`, `POST_NOTIFICATIONS`, `READ_MEDIA_*`, `WRITE_EXTERNAL_STORAGE` | ✅ Selesai (100%) | `AndroidManifest.xml` telah mendeklarasikan seluruh izin jaringan, storage, notifikasi, foreground service, dan `WAKE_LOCK` playback. |
| **Sec 6: Edge Cases** | Handle akun private/invalid link, auto-resume saat offline | ✅ Selesai (100%) | Penanganan akun private/invalid link via Toast, auto-resume/retry saat offline via WorkManager constraints. |
| **Sec 7: Compose UI** | `HomeScreen` (SearchBar, 2-kolom Grid, Card, Badge) & `SettingsScreen` | ✅ Selesai (100%) | Seluruh komponen UI terhubung penuh ke ViewModel & persistensi data nyata. |
| **Sec 8: Scraper Engine** | Strategy Pattern (`InstagramScraper`, `TikTokScraper`, `XScraper`), `MediaItem` | ✅ Selesai (100%) | Strategy Pattern, `MediaItem`, `ScraperFactory`, dan `MultiThreadDownloadEngine` siap. |
| **Sec 9: Room & MediaStore** | `DownloadHistoryEntity`, Room DAO/DB, MediaStore injection | ✅ Selesai (100%) | Room DB, DAO, Repository, dan Scoped Storage Staging siap. |
| **Sec 10: Arsitektur MVVM** | `HomeViewModel`, `SettingsViewModel`, DataStore & UDF | ✅ Selesai (100%) | `HomeViewModel` dan `SettingsViewModel` terhubung penuh ke Room DB & Preferences DataStore. |
| **Sec 12: Networking** | OkHttp Interceptors (User-Agent randomizer, retry, timeout) | ✅ Selesai (100%) | `UserAgentInterceptor`, `InMemoryCookieJar`, `RetryInterceptor`, `NetworkClientProvider`, Thread Budget Policy siap. |
| **Sec 13: CI/CD & Build** | Version Catalog, Kotlin DSL, GitHub Actions Workflow | ✅ Selesai (100%) | Version Catalog, Gradle DSL, `ci.yml`, dan `release.yml` (SHA-256 & GitHub Releases) siap. |

---

## 🎯 2. Peta Jalan Implementasi Bertahap (Phased Roadmap)

---

### 🟢 FASE 1: Fondasi Dependensi, Konfigurasi Gradle & Izin Sistem (SELESAI ✅)
> **Tujuan:** Menyiapkan seluruh pustaka pihak ketiga dan hak akses Android yang diwajibkan oleh arsitektur.

- [x] **1.1. Konfigurasi Version Catalog (`gradle/libs.versions.toml`)**
  - [x] Tambahkan plugin KSP (`com.google.devtools.ksp`).
  - [x] Tambahkan pustaka Room (`androidx.room:room-runtime`, `androidx.room:room-ktx`, `androidx.room:room-compiler`).
  - [x] Tambahkan pustaka WorkManager (`androidx.work:work-runtime-ktx`).
  - [x] Tambahkan pustaka Networking: OkHttp (`com.squareup.okhttp3:okhttp`, `logging-interceptor`) dan Jsoup (`org.jsoup:jsoup`).
  - [x] Tambahkan pustaka DataStore Preferences (`androidx.datastore:datastore-preferences`) untuk persistensi pengaturan.
- [x] **1.2. Update Build Scripts (`build.gradle.kts` & `app/build.gradle.kts`)**
  - [x] Terapkan plugin KSP di root dan modul `:app`.
  - [x] Daftarkan dependensi Room, WorkManager, OkHttp, Jsoup, dan DataStore.
  - [x] Sinkronkan Gradle (`Sync Project`) dan pastikan build lolos tanpa konflik versi.
- [x] **1.3. Konfigurasi Android Manifest (`AndroidManifest.xml`)**
  - [x] Tambahkan permission:
    - `android.permission.INTERNET`
    - `android.permission.ACCESS_NETWORK_STATE`
    - `android.permission.WAKE_LOCK`
    - `android.permission.POST_NOTIFICATIONS` (Android 13+)
    - `android.permission.READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, & `READ_MEDIA_AUDIO` (Android 13+)
    - `android.permission.WRITE_EXTERNAL_STORAGE` (maxSdkVersion=28)
  - [x] Daftarkan `<intent-filter>` untuk menerima tautan dari Share Sheet:
    ```xml
    <action android:name="android.intent.action.SEND" />
    <category android:name="android.intent.category.DEFAULT" />
    <data android:mimeType="text/plain" />
    ```

---

### 🟢 FASE 2: Lapisan Data & Media Storage (Room & MediaStore) (SELESAI ✅)
> **Tujuan:** Membangun penyimpanan lokal persisten untuk riwayat unduhan dan integrasi penyimpanan media publik.

- [x] **2.1. Model Entitas Room (`data/local/entity/DownloadHistoryEntity.kt`)**
  - [x] Buat `@Entity(tableName = "download_history")` dengan kolom:
    - `id: Long` (PrimaryKey autoGenerate = true)
    - `fileName: String`
    - `platform: String` (Instagram, TikTok, X, dll)
    - `thumbnailUri: String?`
    - `mediaUri: String` (URI file di MediaStore)
    - `isVideo: Boolean`
    - `timestamp: Long`
- [x] **2.2. Room DAO (`data/local/dao/DownloadHistoryDao.kt`)**
  - [x] `getAllHistory(): Flow<List<DownloadHistoryEntity>>`
  - [x] `insert(item: DownloadHistoryEntity): Long`
  - [x] `deleteById(id: Long)`
  - [x] `clearAll()`
- [x] **2.3. Room Database (`data/local/AppDatabase.kt`)**
  - [x] Deklarasikan `@Database(entities = [DownloadHistoryEntity::class], version = 1)`
  - [x] Singleton builder untuk `AppDatabase`.
- [x] **2.4. Repository Riwayat (`data/repository/DownloadRepository.kt`)**
  - [x] Abstraksi operasi Room database untuk dikonsumsi oleh ViewModel dan WorkManager.
- [x] **2.5. MediaStore Manager & Scoped Storage Staging (`data/media/MediaStoreManager.kt`)**
  - [x] Implementasi direktori staging di App Private Storage (`context.externalCacheDir` / `cacheDir`).
  - [x] Implementasi transfer stream dari file temp cache ke `MediaStore.Video.Media`, `MediaStore.Images.Media`, atau `MediaStore.Downloads` publik via `ContentResolver.openOutputStream(uri)`.
  - [x] Menangani metadata `IS_PENDING = 1` selama penulisan dan `IS_PENDING = 0` saat selesai.
  - [x] Fungsi pembersihan otomatis untuk menghapus file temp cache setelah berhasil dipindahkan.
  - [x] Konfigurasi direktori album publik: `Pictures/SuzuDownloader` / `Movies/SuzuDownloader`.

---

### 🟢 FASE 3: Lapisan Presentasi & MVVM Refactoring (SELESAI ✅)
> **Tujuan:** Menghubungkan UI Compose yang sudah ada ke `ViewModel` dan sumber data riwayat persisten nyata (UDF Pattern).

- [x] **3.1. Buat `HomeViewModel.kt` (`ui/screens/HomeViewModel.kt`)**
  - [x] Inject/panggil `DownloadRepository`.
  - [x] Expose `val uiState: StateFlow<HomeUiState>` yang mengamati `repository.getAllHistory()`.
  - [x] Fungsi aksi: `downloadUrl(url: String)`, `deleteHistory(id: Long)`, `clearAllHistory()`.
  - [x] Expose `SharedFlow` untuk side-effects (Toast/Snackbar event).
- [x] **3.2. Refactor `HomeUiState.kt` & `HomeScreen.kt`**
  - [x] Perbarui `HomeUiState.Success` agar membungkus data riwayat dari Room.
  - [x] Hubungkan `HomeScreen` ke `HomeViewModel`.
  - [x] Hapus dummy mock list di `MainActivity.kt`.
- [x] **3.3. Persistensi Pengaturan (`SettingsViewModel.kt` / Preferences)**
  - [x] Simpan preferensi tema (System/Light/Dark) ke DataStore.
  - [x] Simpan status toggle "Notifikasi Siaga" ke DataStore.
  - [x] Hubungkan tombol "Hapus Semua Riwayat" ke fungsi `repository.clearAll()`.

---

### 🟢 FASE 4: Scraper Engine, Universal Multi-Thread Engine & Network Layer (SELESAI ✅)
> **Tujuan:** Membangun ekstraksi URL media dengan Strategy Pattern, akselerasi multi-thread segmented download untuk direct link, dan perlindungan anti-bot / anti-rate-limit.

- [x] **4.1. Data Model Media (`data/model/MediaItem.kt`)**
  - [x] Implementasikan struktur sesuai Seksi 8.2:
    ```kotlin
    data class MediaItem(
        val title: String,
        val downloadUrls: List<String>,
        val isVideo: Boolean,
        val sourcePlatform: String // "Instagram", "TikTok", "X", "DirectLink"
    )
    ```
- [x] **4.2. Network Client & Interceptors (`data/network/`)**
  - [x] `UserAgentInterceptor`: Rotasi User-Agent realistis (Chrome/Firefox mobile & desktop).
  - [x] `CookieInterceptor`: Penanganan session cookies via `InMemoryCookieJar`.
  - [x] Timeout dinamis (15-30 detik) dan mekanisme retry otomatis dengan exponential backoff (`RetryInterceptor`).
- [x] **4.3. URL Router / Platform Detector (`scraper/PlatformDetector.kt`)**
  - [x] Fungsi `detectPlatform(url: String): SupportedPlatform` dengan Regex untuk Instagram, Facebook, TikTok, X, YouTube, Reddit, Pinterest, serta `DIRECT_LINK`.
- [x] **4.4. Scraper Strategy Interface & Implementasi (`scraper/`)**
  - [x] Interface `MediaScraper`: `suspend fun extract(url: String): Result<MediaItem>`
  - [x] `InstagramScraper`: Ekstraksi Reel / Post / Carousel via Jsoup & anonymous endpoint.
  - [x] `FacebookScraper`: Ekstraksi Reel / Video publik via HTML parser & graph fallback.
  - [x] `TikTokScraper`: Ekstraksi video tanpa watermark via API & Jsoup HTML fallback.
  - [x] `XScraper`: Ekstraksi video / foto dari post status X/Twitter via Syndication API & OpenGraph fallback.
  - [x] `YouTubeScraper`: Ekstraksi video/audio via NewPipeExtractor native + Cobalt/Invidious fallback.
  - [x] `RedditScraper`: Ekstraksi video DASH (audio dinamis), galeri multi-foto, & gambar i.redd.it dengan follow-redirect (/s/) dan User-Agent khusus.
  - [x] `PinterestScraper`: Ekstraksi foto resolusi penuh (originals) dan video MP4 progresif via __PWS_DATA__ JSON & follow-redirect (pin.it).
  - [x] `DirectLinkScraper`: Ekstraksi nama file dan tipe media untuk unduhan langsung.
  - [x] `ScraperFactory`: Router instansiasi scraper berdasarkan platform terdeteksi.
- [x] **4.5. Universal Multi-Threaded Segmented Engine (`downloader/MultiThreadDownloadEngine.kt`)**
  - [x] Request HTTP `HEAD` untuk memeriksa `Accept-Ranges: bytes` & `Content-Length`.
  - [x] Segmentasi chunks byte (`Range: bytes={start}-{end}`) diunduh paralel via Coroutines.
  - [x] Penulisan paralel aman ke file temp App Cache menggunakan `RandomAccessFile`.
  - [x] **Kebijakan Batas Thread & Anti-Rate-Limit:**
    - Direct Link / File Hosting umum: **4–8 chunks paralel**.
    - CDN Media Sosial (Instagram, TikTok, X): Dibatasi **1–2 chunks** (atau single stream) agar tidak terkena HTTP 429 / pemblokiran IP.
  - [x] Fallback otomatis ke single-thread streaming jika server tidak mendukung Range.
  - [x] Persistent Resume Checkpoints (`.suzu_meta`) & pemulihan unduhan terputus (mirip FDM) tanpa mengulang dari 0%.
  - [x] Pemantauan kecepatan unduhan (Download Speed & ETA) real-time dengan pembaruan progress ter-throttle.
- [x] **4.6. Native HLS Stream Downloader & Remuxer Engine (`downloader/HlsDownloadEngine.kt`)**
  - [x] Parsing Master & Media Playlist HLS (.m3u8) sesuai spesifikasi RFC 8216.
  - [x] Deteksi trek audio terpisah (`#EXT-X-MEDIA:TYPE=AUDIO`) dan muxing otomatis via `AudioExtractor`.
  - [x] Dukungan fMP4 (`#EXT-X-MAP` / `init.mp4`) untuk segmen `.m4s`.
  - [x] Kontinuitas timestamp monotonik saat remuxing ke MP4 via `MediaMuxer`.
  - [x] Dekripsi `AES-128` (`#EXT-X-KEY`) dengan fallback IV 128-bit big-endian sequence number.
  - [x] Resolusi URL relatif & rentang biner (`#EXT-X-BYTERANGE`).
  - [x] Unduhan segmen paralel terbatas (`Semaphore(5)`) dan pembersihan otomatis folder staging.
- [x] **4.7. Unit Testing Scraper & Downloader Engine (`test/.../`)**
  - [x] Pengujian Regex deteksi domain sosmed vs direct link (`PlatformDetectorTest`).
  - [x] Pengujian pembagian range chunk byte, kelipatan, gapless, dan kalkulasi offset (`MultiThreadDownloadEngineTest`).
  - [x] Pengujian ekstraksi nama file dan resolusi scraper factory (`DirectLinkScraperTest`).

---

### 🟢 FASE 5: Background Download Manager (WorkManager Orchestrator) (SELESAI ✅)
> **Tujuan:** Mengorkestrasi seluruh alur unduhan di latar belakang yang tahan gangguan koneksi.

- [x] **5.1. Implementasi `DownloadWorker.kt` (`worker/DownloadWorker.kt`)**
  - [x] Menerima input URL target dari WorkData.
  - [x] Evaluasi URL via `PlatformDetector`.
  - [x] Jika sosmed: Jalankan Scraper Engine ➔ Dapatkan `MediaItem` ➔ Jalankan download ke Cache Temp (1-2 thread).
  - [x] Jika direct link: Jalankan `MultiThreadDownloadEngine` ke Cache Temp (4-8 thread).
  - [x] Finalisasi file: Pindahkan file dari Cache Temp ke MediaStore via `MediaStoreManager`.
  - [x] Hapus file temp di Cache.
  - [x] Simpan catatan riwayat ke Room Database via `DownloadRepository`.
- [x] **5.2. Penanganan Jaringan & Retry Otomatis (Seksi 6)**
  - [x] Atur constraint `NetworkType.CONNECTED` di `DownloadWorkManager`.
  - [x] Set backoff policy jika koneksi internet terputus di tengah jalan (`BackoffPolicy.EXPONENTIAL`).
  - [x] Tampilkan status Toast jika URL invalid atau akun private.

---

### 🟢 FASE 6: Arsitektur Notifikasi & "The Invisible App" (SELESAI ✅)
> **Tujuan:** Mewujudkan pengalaman utama tanpa membuka aplikasi (Direct Reply & Share Intent).

- [x] **6.1. Channel & Grouping Notifikasi (`notification/DownloadNotificationManager.kt`)**
  - [x] Notifikasi Induk (IDLE): Notifikasi standby dengan tombol action `[ 📋 Tempel & Unduh ]`.
  - [x] Notifikasi Anak (ACTIVE): Menampilkan indeterminate / determinate progress bar dan tombol `[ ⏹️ Batal ]`.
  - [x] Notifikasi Sukses (COMPLETED): Notifikasi yang dapat di-swipe dengan tombol `[ ▶️ Buka ]` dan `[ 🔗 Bagikan ]`.
- [x] **6.2. Notifikasi Pintas Direct Reply (`notification/DirectReplyReceiver.kt`)**
  - [x] `RemoteInput` untuk menerima paste teks langsung dari panel notifikasi Android.
  - [x] Memicu `DownloadWorker` segera setelah teks dikirim.
- [x] **6.3. Penanganan Share Intent Latar Belakang (`ui/ShareHandlerActivity.kt`)**
  - [x] Activity transparan / tanpa UI (`Theme.Translucent.NoTitleBar`).
  - [x] Menangkap `Intent.EXTRA_TEXT`, memvalidasi URL, memicu `DownloadWorker`, memunculkan Toast *"Memproses Unduhan..."*, dan langsung memanggil `finish()`.
- [x] **6.4. Standby Service (`service/StandbyService.kt`)**
  - [x] Foreground Service ringan untuk mempertahankan Notifikasi Siaga jika diaktifkan di Pengaturan.

---

### 🟢 FASE 7: CI/CD Pipeline & Rilis APK (SELESAI ✅)
> **Tujuan:** Menjamin keandalan otomatisasi build dan pengujian.

- [x] **7.1. Workflow GitHub Actions (`.github/workflows/ci.yml`)**
  - [x] Trigger otomatis pada push dan pull request ke branch `main` & `master`.
  - [x] Step: Setup JDK, Gradle validation, Linting (`./gradlew lintDebug`), Unit Tests (`./gradlew testDebugUnitTest`), dan build debug APK.
- [x] **7.2. Release Workflow (`.github/workflows/release.yml`)**
  - [x] Trigger otomatis saat pembuatan tag git (contoh `v*`).
  - [x] Build release APK (`./gradlew assembleRelease`).
  - [x] Generate SHA-256 checksum dan upload artifact ke GitHub Releases via `action-gh-release`.

---

### 🟢 FASE 8: Peningkatan Fitur v1.1 & Kesiapan Repositori Publik (SELESAI ✅)
> **Tujuan:** Dokumentasi repositori publik (README & LICENSE GPLv3), pemantauan unduhan aktif di layar utama, ekstraksi audio native, dan pengecekan pembaruan APK via GitHub Releases.

- [x] **8.1. Dokumentasi & Lisensi Repositori**
  - [x] Buat `README.md` komprehensif (fitur, badges, tech stack, cara build).
  - [x] Tambahkan file lisensi `LICENSE` (GNU General Public License v3.0 / GPLv3).
- [x] **8.2. Active Downloads Progress Card di Layar Utama (Fitur A)**
  - [x] Buat komponen `ActiveDownloadCard.kt` dengan progress bar real-time dan tombol pembatalan.
  - [x] `HomeViewModel` mengamati `DownloadWorkManager.getDownloadTasksFlow()` untuk status unduhan aktif.
  - [x] Tampilkan kartu di atas grid riwayat `HomeScreen.kt`.
- [x] **8.3. Audio Extractor Native M4A/MP3 (Fitur B)**
  - [x] Buat `AudioExtractor.kt` menggunakan native Android `MediaExtractor` + `MediaMuxer` (lossless, 0 KB external library).
  - [x] Tambahkan pemilih mode unduh di `UrlInputSection`: `Video (MP4)` vs `Audio Saja (M4A)`.
  - [x] Simpan unduhan audio ke `Music/SuzuDownloader` (`MediaStore.Audio.Media`).
  - [x] Dukung direct audio stream dari scraper (misal TikTok `music.play_url`).
- [x] **8.4. In-App Update Checker via GitHub Releases (Fitur C)**
  - [x] Buat `UpdateChecker.kt` untuk memeriksa tag rilis terbaru dari endpoint GitHub Releases API.
  - [x] Integrasikan tombol "Periksa Pembaruan" dan dialog update APK di `SettingsScreen.kt`.
- [x] **8.5. In-App Media Player (Fitur D - Terimplementasi Penuh)**
  - [x] Diimplementasikan menggunakan **Jetpack Media3 (ExoPlayer)** + **NextLib Media3Ext (FFmpeg)** di `MediaViewerScreen` & `PlaybackService` untuk pemutaran video/audio lokal dan streaming online (termasuk kontrol gesture, kecepatan putar, fullscreen, dan Watch Queue).

---

### 🟢 FASE 9: Browser Sniffer, Rust Adblock, Streaming Arsip, Vault & Hardening (SELESAI ✅)
> **Tujuan:** Memperluas kemampuan ekstraksi web dinamis, pemutaran media langsung dari arsip, isolasi keamanan, dan dukungan multi-platform lengkap.

- [x] **9.1. In-App Browser, WebMediaSniffer & Brave Adblock JNI (`suzu-adblock-jni`)**
  - [x] `BrowserActivity` multi-tab dengan deteksi stream media otomatis (`WebMediaSniffer`, `StreamUrlResolver`).
  - [x] Integrasi Rust `adblock` crate via `BraveAdblockBridge` / `BraveAdblockManager` serta pembaruan filter berkala (`AdblockUpdateWorker`).
- [x] **9.2. Streaming Arsip ZIP & RAR (`suzu-rar-jni`)**
  - [x] `RemoteZipReader`, `RemoteRarReader`, `LocalZipStreamServer`, dan `RarRollingStreamSession`.
  - [x] Fallback native `libarchive` (`RarArchiveBridge` / `libsuzu_rar_jni.so`) untuk RAR terkompresi/solid dan pemutaran arsip lokal.
- [x] **9.3. Keamanan, Vault & Isolasi Proses `:auth`**
  - [x] Private Vault (`VaultManager`) dengan proteksi biometrik.
  - [x] Enkripsi kredensial & cookie berbasis Keystore AES-GCM (`SecureCryptoHelper`).
  - [x] Isolasi WebView login di proses `:auth` (`LoginActivity` + `SuzuApplication.isAuthProcess()`).
- [x] **9.4. Jaringan Lanjutan, Ekspansi Scraper & Kepatuhan 64-bit**
  - [x] Dukungan 14+ platform (termasuk `Threads`, `Bluesky`, `SoundCloud`, `Bandcamp`, `Twitch`, `Dailymotion`, `Vimeo`, dan file hoster).
  - [x] DNS-over-HTTPS (DoH), Proxy HTTP/SOCKS5 (Tor/Orbot), Speed Limiter, Dual-Network eksperimental, dan konfigurasi instance fallback YouTube (Cobalt/Invidious) kustom.
  - [x] Penargetan ABI 64-bit (`arm64-v8a`, `x86_64`), sinkronisasi lokalisasi `values-id`/`values-in`, serta unit test paritas XML.

---

### 🟢 FASE 10: Audio Playback Hardening, Lossless Ogg-Opus & Smart Music Radio (SELESAI ✅)
> **Tujuan:** Memperbaiki kontrak Foreground Service audio, memaksimalkan kualitas/kecepatan unduh audio YouTube, serta menghadirkan pencarian lagu, Bulk Import, dan Smart Radio tanpa login akun Google.

- [x] **10.1. Hardening `PlaybackService`, Mini-Player & Remux Ogg-Opus Lossless**
  - [x] Perbaiki `ForegroundServiceDidNotStartInTimeException` di `PlaybackService` (registrasi `DefaultMediaNotificationProvider`, `addSession`, `sessionActivity`, dan pemenuhan sinkron `startForeground()`).
  - [x] Tambahkan `AudioMiniPlayerBar` di `HomeScreen` dengan penjagaan posisi lagu saat dibuka ulang.
  - [x] Aktifkan remux *lossless* WebM-Opus ➔ Ogg-Opus (`.opus`/`.ogg`) pada Android 10+ di `AudioExtractor` & `DownloadWorker` dengan fallback aman ke `.m4a` + sinkronisasi `MediaStore`.
  - [x] Tambahkan `YOUTUBE_MIN_CHUNK_SIZE = 256 KB` di `MultiThreadDownloadEngine` agar file audio YouTube kecil tetap paralel multi-thread.
- [x] **10.2. Smart Radio Engine, YouTube Music Search & Taste Persistence**
  - [x] `MusicSearchClient` (YouTube Music `Songs` tahan typo + fallback `NewPipeExtractor`) & `SmartRadioEngine` (Deezer ISRC + MusicBrainz + ListenBrainz Labs, Bulk Parser fleksibel, filter non-studio, multi-seed boost, artist cooldown).
  - [x] `MusicRadioRepository` (`suzu_music_radio.json`) untuk artis diblokir, seed favorit, dan playlist tersimpan.
  - [x] Unit test `SmartRadioEngineTest`, `AudioExtractorTest`, `DownloadPostProcessorTest`, `MultiThreadDownloadEngineTest`.
- [x] **10.3. Multi-Track Audio Queue & Smart Music Hub UI (Awal)**
  - [x] Antrean audio multi-track di `PlaybackService` (`playQueue`, `playNext`, *Auto-Next*, *Infinite Radio*, *lazy stream resolve*, `QueueForwardingPlayer`).
  - [x] Integrasi awal Hub Musik (Search + Bulk Paste, Up Next Queue, Blokir Artis, Playlist Tersimpan), tombol di `HomeScreen`, Mini-Player Next/Prev, dan aksi *Buat Smart Radio* di `SpotlightHistoryItemDialog` (kemudian ditingkatkan menjadi halaman penuh `MusicHubScreen` di Fase 11).

---

### 🟢 FASE 11: Evolusi `MusicHubScreen`, Spektrum DSP, Mode Repeat Lanjutan, Intro & Playback Resilience (SELESAI ✅)
> **Tujuan:** Mengubah Hub Musik menjadi pengalaman pemutar penuh (*Hybrid Page*) dengan tema visual, analisis spektrum audio real-time, pencarian YouTube Umum + impor playlist, kontrol repeat/antrean fleksibel, intro perdana, pemulihan cover art, dan ketahanan pemutaran seluler/Bluetooth.

- [x] **11.1. Arsitektur Hybrid `MusicHubScreen`, Tema Pemutar & UX Antrean**
  - [x] Migrasi dari bottom sheet ke halaman penuh `MusicHubScreen` dengan 3 tema `MusicPlayerStyle` (*Spotlight*, *CD Jewel Case* dengan `cd_jewel_case_overlay.png` + *star spindle hub*, dan *Compact*) serta modal `SpotlightFocusOverlay`.
  - [x] Teks judul berjalan (*marquee*), deduplikasi prefiks nama artis (`stripLeadingArtistFromTitle`, `formatUniqueTrackDisplayTitle`), konfirmasi unduh batch / hapus antrean, *auto-focus* ke lagu yang sedang diputar, dan *drag-and-drop* dengan *edge auto-scroll*.
- [x] **11.2. Spektrum Audio 24-Band Real-Time & Kontrol Queue/Repeat**
  - [x] `SpectrumAudioBufferSink` via `TeeAudioProcessor` di `PlaybackService` untuk spektrum PCM **24-band Goertzel** real-time (dengan *bass-kick surge*) tanpa izin mikrofon.
  - [x] Acak antrean (`shuffleQueue()`) dan **4 mode `AudioRepeatMode`** (`OFF`, `ALL`, `ONE`, `SELECTED` — pilih lagu tertentu) lengkap dengan pilihan jumlah pengulangan (`1×`, `2×`, `3×`, `∞`).
- [x] **11.3. Pencarian YouTube Umum, Impor Playlist & Pemulihan Cover Art**
  - [x] Toggle mode pencarian ganda (`MusicSearchMode.YOUTUBE_MUSIC` vs `MusicSearchMode.YOUTUBE_GENERAL`) serta impor langsung **URL Playlist/Channel YouTube** (`YouTubeScraper.isCollectionUrl`) + metadata oEmbed di Cari & Bulk.
  - [x] Persistensi `thumbnailUrl` di `PersistentHistoryIndex`, pemulihan thumbnail YouTube di `MediaRecoveryScanner`, serta tampilan cover art (`MediaMetadataRetriever`) + kontrol Repeat di `AudioPlayerSlide` (`MediaViewerScreen`).
- [x] **11.4. First-Launch Intro & Hardening Playback Jaringan/Bluetooth**
  - [x] `SignatureIntroOverlay` (`suzuya4w` bergaya tanda tangan Prancis dengan efek *shimmer* & *starlight glint*) serta penundaan dialog izin runtime hingga intro selesai.
  - [x] Deklarasi `WAKE_LOCK`, `C.WAKE_MODE_NETWORK`, `DefaultLoadControl` (`20s–120s`), `DefaultLoadErrorHandlingPolicy(6)`, auto-recovery di posisi detik terakhir saat `onPlayerError` (perpindahan jaringan), dan auto-stop audio saat aplikasi ditutup (`onTaskRemoved` / `MainActivity.onDestroy`).

---

### 🟢 FASE 12: Dynamic Island Player, Universal Sniffer, Video Resume & DSP Refinement (SELESAI ✅)

- [x] **12.1. Dynamic Island Player & Custom Seekbar**
  - [x] `DynamicIslandPlayerContainer` dengan 3 state (`IDLE_PILL`, `ACTIVE_PILL`, `EXPANDED`), morphing berbasis `graphicsLayer` (GPU-only), `MiniIslandEqualizer`, `IslandCollapseButton`, dan morph transisi pergantian tema pemutar di `MusicHubScreen`.
  - [x] `DynamicIslandMiniPlayer` melayang di `HomeScreen` (termasuk fallback `StaticMiniPlayerBar`), toggle **Pemutar Dynamic Island** (`KEY_MUSIC_DYNAMIC_ISLAND_ENABLED`) di `SettingsScreen`, serta indikator pill Dynamic Island + rotasi CD berbasis `withFrameNanos` (mempertahankan sudut saat jeda) di `MediaViewerScreen` (`AudioPlayerSlide`).
  - [x] `SleekMusicSeekBar` dengan kapsul gradien, ekspansi thumb taktil, glow halo, animasi shimmer saat resolving, angka tabular (`tnum`), dan dukungan `durationHintMs` pada `AudioPlaybackState` agar seekbar tidak menghilang ketika berpindah ke lagu berikutnya.

- [x] **12.2. Tuning DSP Rock 1024-Sample, Anti-Live-Show Search & Undo Antrean**
  - [x] Refaktor DSP ke `SpectrumAnalyzer` (`FFT_WINDOW = 1024`, `EMIT_INTERVAL_MS = 28L`), normalisasi peak adaptif 3-zona (*Low/Mid/High*), deteksi *positive spectral-flux* (`kickPunch` & `snarePunch`), dan `BAND_GAINS` seimbang, serta tuning decay visual `AudioSpectrumStrip` (`0.034f`, glow `raw > 0.16f`), diverifikasi via `SpectrumAnalyzerTest`.
  - [x] Filter studio `isLiveShowOrEvent` (`LIVE_EVENT_KEYWORDS` & `LIVE_BADGE_REGEX`) di `SmartRadioEngine`, fungsi peringkat `MusicSearchClient.rankStudioResults`, fallback *official audio* bila hasil YTM < 2, perluasan pool `resolveStudioTrack` ke 12 kandidat, dan tombol **Refresh Studio** (`forceStudioBias = true`) di tab Pencarian (`SmartRadioEngineTest`).
  - [x] Snapshot antrean `QueueUndoSnapshot` (`captureQueueSnapshot` / `restoreQueueSnapshot`) di `PlaybackService` untuk tombol **Urungkan (`Undo`)** via Snackbar pada aksi blokir artis atau hapus lagu di *Up Next*, disertai pemulihan kunci string & paritas lokalisasi (`values`, `values-in`, `values-id`) via `StringsLocalizationParityTest`.

- [x] **12.3. Universal Cross-Tab Media Sniffer**
  - [x] Deteksi sniffer universal lintas seluruh `BrowserTab` yang sedang terbuka di `BrowserActivity` (`otherTabsMedia + cachedSnifferItems`), dengan sinkronisasi aksi hapus satuan, bersihkan cache, update item, dan refresh lintas semua tab.
  - [x] Penambahan `SnifferCacheRepository.clearExceptUrls` (diverifikasi di `SnifferCacheRepositoryTest`) agar pembersihan riwayat tidak menghapus stream aktif di tab lain.

- [x] **12.4. Fitur Lanjutkan Menonton Video (*Resume Watching*)**
  - [x] `VideoPlaybackPositionRepository` (`video_resume_positions.json`, TTL 30 hari, maks 40 entri) dengan normalisasi key stream tanpa query token (`pageUrl + fileName`) serta ambang otomatis (abaikan <8 detik; hapus otomatis saat >=92% atau <=15 detik tersisa), diverifikasi lewat `VideoPlaybackPositionRepositoryTest`.
  - [x] Integrasi `VideoPlayerSlide` di `MediaViewerScreen` dengan penyimpanan periodik tiap 5 detik + event lifecycle (`ON_PAUSE`/`ON_STOP`/`onDispose`) dan preferensi **Ingat Posisi Video Terakhir** (`VideoResumeMode`: `ASK_PILL`, `AUTO_RESUME`, `OFF`) di `UserPreferencesRepository` & `SettingsScreen`.

---

### 🟢 FASE 13: Synced Lyrics, Split Audio Mixer, Hybrid Grouping, Direct Archive Streaming, Native YTM Radio & Hardening (SELESAI ✅)
> **Tujuan:** Menyempurnakan sinkronisasi lirik & kualitas kurasi radio/pencarian musik, menambahkan pengelompokan hibrida + streaming `.zip`/`.rar` langsung di Sniffer & Daftar Streaming (dengan pengurutan blok folder utuh), serta menuntaskan bug gestur bottom sheet, overlay seek, dan pembaruan filter adblock.

- [x] **13.1. Split Audio Mixer & Synced LRC Lyrics (`LRCLIB`)**
  - [x] `AudioMixerBottomSheet` untuk kontrol volume terpisah antara **Musik** dan **Stream Video**, termasuk perbaikan tinggi & `contentWindowInsets` pada mode layar penuh.
  - [x] `LyricsClient`, `LyricsModels`, dan `TrackLyricsPanel`: kompensasi latensi output (`PlaybackService.getCurrentOutputLatencyMs()`), perbaikan arah standar LRC `[offset:]`, skoring kandidat ketat + pemilih multi-versi, penyimpanan offset persisten per lagu (`lyrics_offsets_v1.json`), tombol kalibrasi `±0.2s`/`±1s`, tekan lama baris untuk *snap sync*, ekstraksi tag ID3 lokal di `MediaViewerScreen`, serta fallback judul varian/re-uploader (mis. `Nightcore - Phoenix` oleh `Nightcore Zodiac`), diverifikasi via `LrcParserAndLyricsTest`.

- [x] **13.2. Pencarian Musik Sadar Lokal & Overhaul Native YouTube Music Radio**
  - [x] `MusicSearchClient`: permintaan sadar lokal (`gl`/`hl`), penghapusan filter keras palsu pada kata *"live"*, prioritas ranking kreator/artis asli atas kanal *re-uploader*, serta `fetchYouTubeMusicRadio` berbasis playlist native `RDAMVM`/`RD` + fallback `compactVideoRenderer`.
  - [x] `SmartRadioEngine`: pencocokan seed Deezer ketat (`selectMatchingDeezerSeed`), jalur cepat `watchUrl` langsung untuk trek YouTube, dan penerusan `seedVideoIds`/`excludeVideoIds` dari `MusicHubScreen` & `PlaybackService`, diverifikasi via perluasan `SmartRadioEngineTest`.

- [x] **13.3. Media Sniffer Hybrid Grouping, Instant Stream Playlist & Direct `.zip`/`.rar` Streaming**
  - [x] `SnifferMediaGrouper`, `SnifferGroupComponents`, & `SnifferBottomSheet`: pengelompokan hibrida (*Per Seri*, *Per Halaman*, *Daftar* + grup kustom via *drag-and-drop* / Drop Zone Bar / Rename / Merge / Reset / Batch Group), header 2 baris agar judul panjang tidak terjepit tombol, serta pemutaran *Instant Stream Playlist* (`MediaViewerActivity.startOnlineStreamPlaylist` & `LocalPlaylistStore`, diverifikasi via `LocalPlaylistStoreTest`) tanpa mengotori antrian.
  - [x] `StreamUrlResolver.resolveSniffedArchiveItem(...)` & tombol **`▶ Putar Isi Arsip`** + **`+ Antrian`** langsung pada kartu `.zip`/`.rar` di `SnifferBottomSheet` dengan penerusan header/cookie WebView dan pemberian nama grup otomatis (`cleanArchiveGroupTitle`).

- [x] **13.4. Daftar Streaming (*Watch Queue*) Bergrup & Pengurutan Blok Folder Utuh**
  - [x] `WatchQueueBottomSheet`, `StreamPlaylistRepository` (`removeItems`, `updateCustomGroups`), & `UserPreferencesRepository` (`isWatchQueueGroupedSync`): toggle persisten **Per Seri** (default) vs **Daftar**, mode `preserveGroupOrder = true` agar seri 1 episode bisa disisipkan di antara folder anime multi-episode, tombol **`▲`/`▼`** di header grup (`SnifferMediaGrouper.reorderGroupBlocks`) untuk menggeser blok folder utuh sekaligus menyinkronkan urutan `Putar Semua`, *smart initial collapse*, *drag-to-group*, dan aksi per grup (*Putar*, *Ganti Nama*, *Gabung*, *Reset*, *Unduh*, *Hapus Grup*), diverifikasi via `SnifferMediaGrouperTest` & `StringsLocalizationParityTest`.

- [x] **13.5. Hardening Gestur Bottom Sheet, Double-Tap Seek Overlay & Adblock Paralel**
  - [x] `BottomSheetNestedScroll`: menghentikan konsumsi `NestedScrollSource.SideEffect` dan melacak `sheetDraggedDownInGesture` untuk menghilangkan bug `ModalBottomSheet` macet melayang di tengah layar (diverifikasi via `BottomSheetNestedScrollTest`), plus perbaikan `contentWindowInsets` modal di `MediaViewerScreen` & `AudioMixerBottomSheet`.
  - [x] `MediaViewerScreen`: perbaikan race condition overlay double-tap `+10s`/`-10s` & HUD kecerahan/volume dengan counter monotonik `seq`, akumulasi `seekByDelta`, dan deteksi lengkap seluruh 7 modal + mode PiP untuk auto-hide kontrol.
  - [x] `BraveAdblockManager`, `SuzuApplication`, & `SettingsViewModel`: pengunduhan paralel filter adblock (`async`/`awaitAll`), pemicu auto-update background saat *fresh install* atau cache > 3 hari, dan pembaruan reaktif `observeLastAdblockUpdateTimestamp`.

---

### 🟢 FASE 14: Evolusi Smart Radio & Music Hub (Artis/Album/TikTok/Playlist/Stats), Subtitle Bergaya Anime & Hardening RAR Rolling Stream (SELESAI ✅)
> **Tujuan:** Meningkatkan kualitas kurasi Smart Radio agar setara YouTube Music native (*continuation*, mood tuner, tab *Related*, sinyal sesi, & deduplikasi label), memperkaya eksplorasi Hub Musik (Artis, Album, TikTok, Liked Songs, Playlist CRUD, Share, Stats for Nerds), mempercantik tampilan subtitle video, serta menuntaskan bug `ARCHIVE_ERROR` dan *cache-thrashing* saat streaming arsip RAR multi-episode.

- [x] **14.1. Overhaul Native YTM Radio (`continuationToken`, Mood Tuner, Sinyal Sesi & Deduplikasi Label)**
  - [x] `MusicSearchClient`: perbaikan parsing `playlistPanelVideoWrapperRenderer` (`collectPrimaryPlaylistPanelRenderers` melewati `counterpart`/`counterpartRenderer`), `fetchYouTubeMusicRadioPage` (`YtMusicRadioPage` dengan `continuationToken`, `visitorData`, `relatedBrowseId` `MPTRt_...`, `RadioMood.tunerSettingValue`, & otentikasi opsional cookie YouTube `SAPISIDHASH`), serta `fetchYouTubeMusicRelated`.
  - [x] `SmartRadioEngine` & `PlaybackService`: `generateRadioWithSession`, `RadioSessionContext` (refill berbasis *continuation*, kontinuitas `initialRecentArtists`, boost `likedSeeds`/`likedSongs`, penalti quick-skip 1.5–20s & bonus full-play ≥ 45s), deduplikasi `enqueueAll` (URL/`videoId`/`normalizeForDedupe`), serta normalisasi sadar label rekaman (`isLikelyRecordLabel`, `cleanLabelArtistAndTitle`, `primaryArtistKey`, `normalizeForDedupe`).
  - [x] `MusicHubScreen` & `MusicRadioRepository`: persistensi `radioMood` dan chip **Radio Mood Tuner** (`Normal`, `Familiar`, `Discover`, `Popular`, `Deep Cuts`) di *Up Next*.

- [x] **14.2. Eksplorasi Artis & Album, Multi-Artis Kolaborasi & Audio TikTok**
  - [x] `MusicSearchClient` & `MusicHubScreen`: mode pencarian `Artis` (`MusicSearchMode.ARTISTS`, `searchArtists`), kartu artis inline di hasil *YT Music (Studio)* (`selectInlineArtistsForSongQuery`), halaman **Profil Artis** (`fetchArtistProfile` + ekspansi `VL...` top songs hingga 25 lagu, *Albums & Singles*, *Similar Artists* dengan navigasi stack `BackHandler`), halaman **Detail Album** (`fetchAlbumDetail`, `searchAlbums`), serta dukungan tautan multi-artis (`MusicArtistLink` / `resolvedArtistLinks()`) dan `albumBrowseId` di menu `⋮`.
  - [x] `TikTokScraper`, `SmartRadioEngine`, `PlaybackService`, & `MusicHubScreen`: `extractAudioMetadata` (`data.music_info` & `/music/<slug>-<id>` ➔ `buildFullTrackQuery`), parser bulk campur URL/koma/teks share TikTok tanpa memutus `_` pada URL (`extractSupportedMediaUrl`), pemutaran TikTok *lazy-resolve* dengan header `Referer: https://www.tiktok.com/`, opsi **"Tambah Antrean"** di dialog Bulk, dan aksi **"Cari versi full di YT Music"** (diverifikasi via `TikTokScraperTest` & `SmartRadioEngineTest`).

- [x] **14.3. Liked Songs, Manajemen Playlist Penuh, Menu `⋮` *Up Next*, Share & Stats for Nerds**
  - [x] `MusicRadioRepository` & `MusicHubScreen`: persistensi `likedSongs`, kartu & detail **Lagu Disukai**, dialog **Simpan ke Playlist** (pilih playlist / buat baru), halaman detail playlist tersimpan (`SavedCollectionDetailSection`) dengan aksi *Ganti Nama* & *Hapus Lagu*, menu `⋮` lengkap + tombol ❤️ pada `UpNextQueueRow`, Android Share Sheet (**Bagikan**), dan dialog **Stats for Nerds (`Info Audio`)** live-updating (`PlaybackService.getActiveAudioStats()`) beserta tombol salin.

- [x] **14.4. Hardening RAR Rolling Stream (Grace Period 3 Menit, Anti Preload Thrashing & Validasi HTTP 206)**
  - [x] `RarRollingStreamSession`: penambahan `validateRangeHttpResponse` (menolak `Content-Type: text/html` dan respons non-`206` / `Content-Range` tidak sesuai saat `startPos > 0` agar byte 0 tidak memicu `ARCHIVE_ERROR` di `libarchive`) serta `isCompleted()` dan pelaporan `lastUpstreamError` yang jelas (diverifikasi via `RemoteRarReaderTest`).
  - [x] `LocalZipStreamServer` & `MediaViewerScreen`: pelacakan token aktif (`extractTokenFromLocalUri`, `setActivePlaybackToken`), blokir preload ExoPlayer untuk episode RAR non-aktif (HTTP `503`) saat episode aktif masih buffering, retensi LRU maks 2 sesi (`MAX_RETAINED_ROLLING_SESSIONS = 2`), **grace period 3 menit** (`scheduleDeferredRollingCleanup` / `cancelDeferredRollingCleanup`) saat pemutar ditutup, dan pencocokan status `rollingProgress` berbasis token aktif.

- [x] **14.5. Subtitle Bergaya Player Anime & Pemilih Tampilan Subtitle Live**
  - [x] `UserPreferencesRepository` & `MediaViewerScreen`: penambahan `SubtitleStylePreset` (`OUTLINE` default, `DROP_SHADOW`, `SEMI_TRANSPARENT`, `BLACK_BOX`), `SubtitleSizePreset` (`SMALL`, `MEDIUM`, `LARGE`, `EXTRA_LARGE`), `applyPlayerSubtitleAppearance` (default latar transparan + outline hitam `EDGE_TYPE_OUTLINE`), dan pemilih **Tampilan Subtitle** secara *live* di bottom sheet *Audio & Subtitle*, disertai sinkronisasi lokalisasi `values`/`values-id`/`values-in` (lolos `StringsLocalizationParityTest`).

---

### 🟢 FASE 15: PC/Laptop RAR Relay v2, Progressive MKV Seeking, Crash-Safe ASS Subtitle & Strategi Maraton/Fast-Pull (SELESAI ✅)
> **Tujuan:** Mempercepat & menstabilkan streaming arsip RAR terkompresi via PC Companion Relay (anti-putus di tengah jalan), memungkinkan skip maju/mundur progresif sebelum buffering 100% tanpa reset ke `00:00`, mengatasi crash subtitle ASS fansub di Media3 1.5.1, serta menghadirkan pilihan strategi cache (*On-the-Fly*, *Maraton Pintar*, *PC Fast-Pull*) + simpan permanen 1-klik.

- [x] **15.1. Hardening PC Companion RAR Relay (`suzu-rar-relay/relay.py`, `RarRelayClient`, `DualNetworkDataSourceFactory`)**
  - [x] `relay.py`: pelacakan `active_streams` (`begin_stream`/`end_stream`) agar `cleanup_idle_loop()` tidak pernah menghapus sesi yang masih streaming, kenaikan `IDLE_SESSION_TTL_SEC = 1800` (30 menit idle), pembaruan `sess.touch()` di dalam loop transfer + flush berkala 256 KB, serta opsi soket `TCP_NODELAY` & `SO_KEEPALIVE`.
  - [x] `RarRelayClient` & `SuzuApplication`: *pre-warm* auto-discovery saat startup, UDP broadcast 2-burst (~850 ms) + fallback TCP `/health` ke `lastKnownRelay`, *heartbeat* 45 dtk pasca-100%, *auto-reconnect/resume* hingga 10× pada `streamSlice()` + pemulihan HTTP `404` & cek ulang IP LAN, serta isolasi penuh `localProxyClient` (`Proxy.NO_PROXY`) di `DualNetworkDataSourceFactory`.
  - [x] `MediaViewerScreen`: auto-recovery diam-diam hingga 2× untuk error IO lokal sementara, perbaikan `Content-Length` (`uncompressedSize`) dan sinkronisasi `sessionCreateLock` + `lastProgressByToken` di `LocalZipStreamServer`.

- [x] **15.2. Progressive MKV Cluster Seeking & Crash-Safe ASS Subtitle Parser**
  - [x] `MkvProgressiveClusterIndex`, `MkvClusterScanner` (`relay.py`), & `ProgressiveMkvExtractor`: pemindaian EBML struktural (`Segment` ➔ `Info/TimecodeScale` ➔ `Cluster/Timecode`, melewati `Attachments`/font) secara inkremental di HP maupun PC Relay (`?fromCluster=N`) untuk menyediakan `ProgressiveClusterSeekMap` aktif sejak awal video; pengaman `safeSeekTo()` di `MediaViewerScreen` menampilkan batas `"Skip s/d MM:SS"` dan tidak pernah memanggil `seekTo()` pada stream `Unseekable` (mencegah reset ke `00:00`).
  - [x] `SafeSubtitleParserFactory`: membungkus `DefaultSubtitleParserFactory` (baik streaming maupun lokal) untuk menangkap `IllegalStateException` dari bug Media3 1.5.1 `SsaParser` pada paket subtitle ASS fansub tanpa `BlockDuration` (diverifikasi via `SafeSubtitleParserFactoryTest` & `MkvProgressiveClusterIndexTest`).

- [x] **15.3. Opsi Strategi Cache & Maraton RAR + Simpan Episode 1-Klik**
  - [x] `UserPreferencesRepository` & `SettingsScreen`: penambahan pilihan `RarStreamStrategy` (**On-the-Fly**, **Maraton Pintar**, **PC Fast-Pull ke Cache HP**) lengkap dengan lokalisasi `values`/`values-id`/`values-in` (lolos `StringsLocalizationParityTest`).
  - [x] `PcRelayRollingSession` (`localMirrorCacheDir`), `LocalZipStreamServer`, & `MediaViewerScreen`: *PC Fast-Pull* menyalin hasil ekstraksi PC ke cache lokal HP secepat Wi-Fi LAN sehingga kebal Wi-Fi putus/PC mati (diverifikasi via `RarRelayClientTest`), **Maraton Pintar** dengan jendela 3 episode + `triggerMarathonPreload()` + prioritas dinamis pembatalan preload saat pindah/mundur episode, serta tombol **Simpan Episode ke Penyimpanan** di menu `⋮` pemutar (`saveRollingEpisodeToStorage`).

---

### 🟢 FASE 16: Animasi Keluar Spotlight, Drag-and-Drop Playlist Tersimpan, Penyeragaman Tautan & Manajemen Rename File (SELESAI ✅)
> **Tujuan:** Memperhalus transisi penutupan `SpotlightFocusOverlay` di Smart Music & Radio, menghadirkan pengurutan *drag-and-drop* pada daftar playlist tersimpan beserta isi lagunya, menyeragamkan perilaku *Buka Tautan* antara Beranda dan Player, serta menambahkan fitur Ubah Nama File in-app + sinkronisasi otomatis rename eksternal tanpa kehilangan tautan sumber.

- [x] **16.1. Animasi Masuk & Keluar Spotlight Cover Music (`MusicHubScreen`)**
  - [x] Memindahkan `AnimatedVisibility` ke level luar `SpotlightFocusOverlay` dengan `fadeIn`/`fadeOut` pada backdrop gelap dan `animateEnterExit(scaleIn / scaleOut)` pada kartu fokus agar animasi keluar berjalan mulus saat tap area luar, tombol Back (`BackHandler`), maupun saat playback berhenti.
  - [x] Menyimpan snapshot state playback terakhir (`lastSpotlightState`) agar kartu tidak berkedip kosong selama animasi keluar dan otomatis mereset `showSpotlightFocus` ketika playback nonaktif.

- [x] **16.2. Drag-and-Drop Daftar Playlist Tersimpan, Isi Playlist & Lagu Disukai (`MusicRadioRepository`, `MusicHubScreen`)**
  - [x] Menambahkan `moveSavedPlaylist`, `moveTrackInPlaylist`, `moveLikedSong`, dan `persistChanges` pada `MusicRadioRepository` (update in-memory instan selama *drag* dan tulis ke `suzu_music_radio.json` saat *drag* selesai).
  - [x] Menambahkan `SectionDragReorderState` (handle `≡` + *long-press*, *haptic feedback*, *edge auto-scroll* terbatas dalam seksi, efek angkat + dimming, dan *spring settling*) pada daftar Playlist Tersimpan maupun `SavedCollectionDetailSection` (Playlist & Lagu Disukai).

- [x] **16.3. Penyeragaman Buka Tautan Info File di Beranda & Player (`MediaViewerHelper`, `MediaViewerScreen`, `MainActivity`, `MediaViewerActivity`)**
  - [x] Menambahkan `MediaViewerHelper.openExternalUrl` (`Intent.ACTION_VIEW` + flag `onNavigatingAway` anti auto-PiP) untuk `FileInfoBottomSheet` pada media lokal/unduhan di dalam Player agar konsisten membuka aplikasi native (Facebook, YouTube, TikTok, dll.) seperti di Beranda & Spotlight, sementara mode streaming online (`isStreaming == true`) tetap membuka di in-app `BrowserActivity`.

- [x] **16.4. Fitur Ubah Nama File In-App & Sinkronisasi Otomatis Rename Eksternal (`MediaStoreManager`, `VaultManager`, `PersistentHistoryIndex`, `SafHistoryHelper`, `HomeViewModel`, `FileInfoBottomSheet`)**
  - [x] Menambahkan `MediaStoreManager.sanitizeRenamedFileName`, `queryDisplayName`, dan `renamePhysicalMedia` (mendukung MediaStore Android 8–15+ termasuk alur izin `MediaStore.createWriteRequest`/`RecoverableSecurityException`, SAF `DocumentsContract.renameDocument`, dan `file://`) serta `VaultManager.renameVaultFile` (termasuk pemindahan thumbnail brankas).
  - [x] Menambahkan `PersistentHistoryIndex.renameRecord` dan `SafHistoryHelper.renameSafDownloadHistory`, serta sinkronisasi otomatis rename *in-place* eksternal (Galeri/File Manager) di `HomeViewModel.performHistorySyncPass` agar `fileName` dan tautan sumber selalu sinkron.
  - [x] Menambahkan `RenameFileDialog` (ekstensi terkunci sebagai *suffix*) dan akses aksi **Ubah Nama** di menu `⋮` (`DownloadHistoryCard`, `DownloadHistoryListItem`), `SpotlightHistoryItemDialog`, Brankas Pribadi, dan `FileInfoBottomSheet` (Beranda & Player dengan `MainActivity.updateViewerSlideAfterRename`), lengkap dengan lokalisasi `values`/`values-id`/`values-in`.

---

### 🟢 FASE 17: Cast ke PC Companion (mpv / VLC / Browser), Playlist Native & Sinkronisasi Wake-from-Sleep (SELESAI ✅)
> **Tujuan:** Memungkinkan pemutaran video lokal, stream online (MP4/MKV/HLS), maupun playlist arsip ZIP/RAR langsung di layar PC via `suzu-rar-relay` v3 dengan deteksi otomatis `mpv`/`VLC`/Browser, tombol Prev/Next & Auto-Next langsung di pemutar PC, ketahanan penuh terhadap HP sleep/putus upstream, serta sinkronisasi episode dua arah saat HP bangun kembali.

- [x] **17.1. PC Companion Cast Engine v3 (`suzu-rar-relay/relay.py`)**
  - [x] Menambahkan `CastManager` dengan deteksi otomatis `mpv` (termasuk pencarian build portabel Windows via `_find_portable_exe_in_roots` & Windows Registry `_find_windows_registry_exe`, plus argumen `--mpv-path`/`--vlc-path`), `VLC`, dan fallback Built-in Web Player (`/cast` dengan HTML5 + `hls.js`).
  - [x] Menambahkan endpoint Cast (`/api/cast/start`, `/api/cast/status`, `/api/cast/command`, `DELETE /api/cast`), kontrol IPC `mpv` (`--input-ipc-server`), HTTP remote `VLC`, serta proxy stream `proxy_cast_stream` dengan penerusan header/cookie, rewrite manifest HLS, direct byte-slice ZIP/RAR Store (`sliceOffset`/`sliceLength`), dan auto-resume HTTP `Range` hingga 8×.
  - [x] Menambahkan flag stabilitas `mpv` (`--cache=yes`, `--demuxer-max-bytes=384MiB`, `--network-timeout=90`, `--stream-lavf-o=reconnect=1,...`, `--ytdl=no`), reset properti global `start="none"` setelah episode awal berjalan (serta `:start-time=` per-item pada VLC), mode progressive Cast (`Accept-Ranges: none` saat RAR masih mengekstrak agar tidak tertahan membaca Cues MKV), dan penyaringan noise `WinError 10054`/`ConnectionResetError` pada `ThreadingHttpServer.handle_error`.

- [x] **17.2. Native Playlist Cast, Lazy RAR On-Demand & Multi-File LAN Server (`relay.py`, `LocalLanMediaServer`, `RarRelayClient`, `PcCastBottomSheet`)**
  - [x] Menambahkan endpoint `/api/cast/playlist/<id>.m3u` dan `/api/cast/item/<id>/<idx>/<encodedName>` (dengan *percent-encoding* `safe=".-_"` kompatibel `libcurl`) agar tombol **`|<` / `>|`** & **Auto-Next** aktif langsung di `mpv`, `VLC`, dan Web Player `/cast`.
  - [x] Menambahkan `LocalLanMediaServer` (server HTTP LAN ber-token 24 karakter dengan `exposePlaylistForLan`, `PARTIAL_WAKE_LOCK` + `WifiLock`, dan tanpa read-timeout pasca-header) khusus untuk file lokal HP/Vault.
  - [x] Menambahkan `CastPlaylistItem`, `launchPlaylistCastToPc`, `PcCastPickerBottomSheet`, `PcCastRemoteOverlay`, dan preferensi `PcCastPlayerPreference` (`AUTO`/`MPV`/`VLC`/`BROWSER`) di `UserPreferencesRepository`, dengan jalur **Direct PC-to-Internet** (tanpa hop lewat HP untuk arsip remote ZIP/RAR & URL publik) serta pengiriman `rarMeta` untuk ekstraksi RAR lazy on-demand dan pemulihan otomatis pasca-restart `relay.py`.

- [x] **17.3. Sinkronisasi Dua Arah HP ↔ PC & Pemulihan Wake-from-Sleep (`MediaViewerScreen`, `RarRelayClientTest`)**
  - [x] Menghubungkan kontrol Cast pada `MediaViewerScreen` (tombol Cast di top bar & menu `⋮`, perintah ringan `prev`/`next`, dan sinkronisasi `currentIndex`/`totalItems` dua arah).
  - [x] Menambahkan sinkronisasi instan saat HP bangun dari sleep (`ON_RESUME` dengan 3× retry tunggu Wi-Fi), persistensi `savedCastHostPort`/`savedCastId` via `rememberSaveable` (tahan Activity recreation MIUI), pelestarian `currentIndex`/`totalItems` pada `DELETE /api/cast` & `stopActiveCast()`, serta pencatatan progres Cast ke `onPlaybackSnapshot` & `VideoPlaybackPositionRepository`.
  - [x] Melengkapi lokalisasi `values`/`values-id`/`values-in` dan unit test parsing Cast/playlist & Byte-Range di `RarRelayClientTest` (lolos `compileDebugKotlin testDebugUnitTest` & `StringsLocalizationParityTest`).

---

### 🟢 FASE 18: Sleep Timer, Kontrol Sub/Audio/Speed di PC Cast & Pelengkapan Backup v2 (SELESAI ✅)
> **Tujuan:** Menutup celah harian penting tanpa menambah beban arsitektur: menghadirkan Sleep Timer terpadu untuk Musik, Video, dan PC Cast; kontrol ganti Subtitle, Audio Track, dan Kecepatan Putar langsung dari remote HP saat Cast ke PC; serta menyertakan posisi resume video ke Full Backup JSON v2.

- [x] **18.1. Sleep Timer Terpadu (`SleepTimerBottomSheet`, `PlaybackService`, `MusicHubScreen`, `MediaViewerScreen`)**
  - [x] Menambahkan `SleepTimerState` di `PlaybackService` (countdown persisten berbasis `SystemClock.elapsedRealtime()` dengan fade-out lembut sebelum pause, `+5 mnt`, & mode *"Setelah lagu ini selesai"*).
  - [x] Menambahkan `SleepTimerBottomSheet` bersama dan mengintegrasikannya ke `MusicHubScreen`, `AudioPlayerSlide`, dan `VideoPlayerSlide` (termasuk penghentian otomatis untuk Cast PC & transisi episode ExoPlayer).
- [x] **18.2. Kontrol Subtitle, Audio Track & Speed pada PC Cast (`relay.py`, `RarRelayClient`, `PcCastBottomSheet`, `MediaViewerScreen`)**
  - [x] Memperluas `CastManager` (`relay.py`) dengan pembacaan `track-list` & `speed` di `mpv`, `rate`/`subtitle_track`/`audio_track` di `VLC`, `playbackRate` di Web Player `/cast`, serta perintah `speed`, `sub_track`, dan `audio_track`.
  - [x] Memperbarui `RarRelayClient.CastStatus` (`CastTrackInfo`, `speed`, `subTracks`, `audioTracks`) dan menambahkan pill pemilih **Kecepatan**, **Subtitle**, dan **Audio** di `PcCastRemoteOverlay`, diverifikasi via `RarRelayClientTest`.
- [x] **18.3. Pelengkapan Full Backup JSON v2 (`HistoryBackupManager`, `VideoPlaybackPositionRepository`, `HistoryBackupJsonTest`)**
  - [x] Menambahkan `reloadFromDisk` pada `VideoPlaybackPositionRepository` dan menyertakan `video_resume_positions.json` (`videoResumePositions`) ke ekspor/impor `HistoryBackupManager`, diverifikasi via `HistoryBackupJsonTest`.

---

## 📌 Aturan Pengerjaan Lanjutan
1. Jalankan fase secara berurutan (**Fase 1 ➔ Fase 2 ➔ dst**).
2. Setelah satu butir pekerjaan selesai diuji dan lolos kompilasi, ubah `[ ]` menjadi `[x]`.
3. Komit pekerjaan ke Git setelah setiap fase selesai untuk menjaga riwayat proyek tetap rapi.
