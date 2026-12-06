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

## 📌 Aturan Pengerjaan Lanjutan
1. Jalankan fase secara berurutan (**Fase 1 ➔ Fase 2 ➔ dst**).
2. Setelah satu butir pekerjaan selesai diuji dan lolos kompilasi, ubah `[ ]` menjadi `[x]`.
3. Komit pekerjaan ke Git setelah setiap fase selesai untuk menjaga riwayat proyek tetap rapi.
