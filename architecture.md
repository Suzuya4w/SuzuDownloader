# 📱 Arsitektur Sistem: Suzu Downloader (The Invisible App)

## 📌 1. Ringkasan Proyek

**Suzu Downloader** adalah aplikasi pengunduh dan pemutar media serbaguna untuk Android (`minSdk = 26`, target ABI 64-bit `arm64-v8a` dan `x86_64`) yang dirancang dengan filosofi **"The Invisible App"** sekaligus menyediakan hub manajemen media lengkap di dalam aplikasi.

Aplikasi memadukan:
* **Jalur Tanpa Friksi (Background-first):** OS Share Intent (`ShareHandlerActivity`), Notifikasi Pintas (`DirectReplyReceiver` + `StandbyService`), dan Quick Settings Tile (`QuickDownloadTileService` / `QuickTileHandlerActivity`).
* **Mesin Pengunduh Multi-Protokol:** Scraper 14+ platform sosial, `MultiThreadDownloadEngine` (HTTP Byte-Range + persistent `.suzu_meta` resume), `HlsDownloadEngine` (`.m3u8` + `AES-128` + fMP4), dan `DashDownloadEngine` (`.mpd`).
* **In-App Browser, Media Sniffer & Player:** WebView multi-tab dengan adblock engine Rust (`suzu-adblock-jni`), pemutar video/audio Media3 + NextLib FFmpeg (`MediaViewerScreen` + `PlaybackService` dengan Mini-Player, spektrum 24-band Goertzel PCM, repeat/shuffle, dan antrean audio multi-track), Smart Music & Radio (`MusicHubScreen`, `SmartRadioEngine`, `MusicSearchClient`), animasi pembuka `SignatureIntroOverlay`, serta streaming arsip ZIP/RAR jarak jauh (`RemoteZipReader`, `RemoteRarReader`, `LocalZipStreamServer`, `suzu-rar-jni`).
* **Privasi & Keamanan:** Private Vault (terproteksi biometrik), isolasi proses login (`LoginActivity` di `:auth`), DNS-over-HTTPS (DoH), Proxy HTTP/SOCKS5, serta enkripsi AES-GCM berbasis Android Keystore (`SecureCryptoHelper`).
* **Multi-bahasa:** `values` (English) serta `values-in` dan `values-id` (Indonesian) dengan verifikasi paritas key otomatis di unit test.

> **Catatan Ukuran APK:** Karena membundel Media3 + NextLib FFmpeg, Rust `adblock` engine (`libsuzu_adblock_jni.so`), dan `libarchive` JNI (`libsuzu_rar_jni.so`) untuk ABI 64-bit (`arm64-v8a`, `x86_64`), ukuran APK rilis universal berada di kisaran ~30–42 MB (bukan `< 5 MB`).

---

## 🛠️ 2. Tech Stack & Komponen Utama

* **Bahasa & UI:** Kotlin, Jetpack Compose (Material 3), Coroutines & Flow.
* **Dependency Injection:** Manual DI melalui [`AppContainer`](app/src/main/java/com/suzu/downloader/di/AppContainer.kt) di [`SuzuApplication`](app/src/main/java/com/suzu/downloader/SuzuApplication.kt).
* **Orkestrasi & Background:** `WorkManager` (`QueueOrchestrator`, `DownloadWorker`, `ScheduleTriggerWorker`, `AdblockUpdateWorker`) & `AlarmManager` (`ScheduleAlarmReceiver`).
* **Persistensi Data:** Room Database v6 (`AppDatabase` dengan migrasi `1->6`), `PersistentHistoryIndex`, dan Jetpack `DataStore Preferences` (`UserPreferencesRepository`).
* **Media & Storage:** Scoped Storage (`MediaStoreManager`), SAF custom folder, `AudioExtractor` (native `MediaExtractor`/`MediaMuxer`, remux *lossless* Ogg-Opus di Android 10+ & fallback AAC), Jetpack `Media3`, dan `NextLib Media3Ext`.
* **Networking & Parsing:** `OkHttp 4` (DoH, Proxy, Speed Limiter via `BandwidthLimiter`, `UserAgentInterceptor`, `RetryInterceptor`, `InMemoryCookieJar`), `Jsoup`, `NewPipeExtractor`, serta fallback Cobalt/Invidious yang dapat dikustomisasi.
* **Modul Native JNI:**
  * `suzu-adblock-jni` (Rust + `adblock` crate) ➔ `libsuzu_adblock_jni.so`
  * `suzu-rar-jni` (C + `libarchive`) ➔ `libsuzu_rar_jni.so`

---

## 🔄 3. Alur Pengguna Utama (User Flows)

1. **Direct Reply & Quick Tile:** Pengguna mengetuk tombol pada notifikasi siaga atau Quick Settings Tile untuk langsung mengirim URL ke `QueueOrchestrator` tanpa membuka layar penuh.
2. **Android Share Intent:** `ShareHandlerActivity` (transparan) menangkap `ACTION_SEND`, menjadwalkan tugas ke `QueueOrchestrator`, menampilkan Toast singkat, lalu langsung `finish()`.
3. **Dashboard (`HomeScreen`), Preview & Batch Queue:** Pengguna menempel satu atau banyak URL sekaligus, memilih format/kualitas di Unified Preview (atau langsung mengunduh/menjadwalkan), memantau progres aktif, memutar media, atau memindahkan item ke Private Vault.
4. **In-App Browser & Sniffer (`BrowserActivity`):** Pengguna menjelajahi situs dengan proteksi Brave Adblock Rust; stream media yang terdeteksi oleh `WebMediaSniffer` / `StreamUrlResolver` dapat langsung diputar di `MediaViewerScreen`, masuk *Watch Queue*, atau diunduh.
5. **Smart Music & Radio (`MusicHubScreen`):** Pengguna mencari lagu lewat mode **YouTube Music (Studio)** atau **YouTube (Umum)** tanpa login, menempel banyak lagu sekaligus atau **URL Playlist/Channel YouTube** (*Bulk Paste*), atau memulai Smart Radio dari riwayat audio; pengguna dapat memilih tema pemutar (*Spotlight*, *CD Jewel Case*, *Compact*), melihat spektrum real-time 24-band dan *Spotlight Focus*, mengatur *Shuffle* dan *Repeat* (`Off`/`All`/`One`/`Selected` dengan hitungan `1×`–`∞`), sementara `PlaybackService` memutar file lokal offline jika tersedia atau melakukan *lazy resolve* URL YouTube sebelum playback.
6. **First-Launch Signature Intro (`SignatureIntroOverlay`):** Pada peluncuran perdana, aplikasi menampilkan animasi kaligrafi *French signature* (`suzuya4w`) dan menunda prompt izin runtime hingga intro selesai agar tidak tumpang tindih.

---

## 🧠 4. Arsitektur Mesin Pengunduh & Streaming

### 4.1. URL Routing & Scraper (`scraper/`)
* `PlatformDetector` mendeteksi 14 platform sosial (`Instagram`, `Facebook`, `TikTok`, `X`, `YouTube`, `Reddit`, `Pinterest`, `Threads`, `Bluesky`, `SoundCloud`, `Bandcamp`, `Twitch`, `Dailymotion`, `Vimeo`) atau `DirectLink`.
* `ScraperFactory` meneruskan URL ke implementasi `MediaScraper` masing-masing dan menghasilkan `MediaItem` + daftar `MediaFormatOption` (termasuk flag `requiresAudioMux` untuk membedakan stream video-only DASH dari stream progressive).
* `YouTubeScraper` memprioritaskan `NewPipeExtractor` on-device dan mendukung fallback ke instance Cobalt (dengan opsi URL & API Key kustom) serta Invidious.

### 4.2. Queue & Download Worker (`orchestrator/` & `worker/`)
* `QueueOrchestrator` menggunakan Room sebagai *single source of truth* dengan `Mutex` untuk menegakkan batas unduhan simultan (`maxConcurrentDownloads`), antrean terjadwal (*one-shot* `WorkManager` + `AlarmManager`), dan pemecahan carousel.
* `DownloadWorker` memilih engine berdasarkan URL (`HlsDownloadEngine`, `DashDownloadEngine`, atau `MultiThreadDownloadEngine`), mendukung auto-refresh URL CDN kedaluwarsa (`HTTP 403/410`), dan melakukan cek track audio lokal via `AudioExtractor.getAudioTrackInfo()` sebelum mengunduh/me-mux audio terpisah.

### 4.3. Streaming Arsip ZIP/RAR (`RemoteZipReader`, `RemoteRarReader`, `LocalZipStreamServer`)
* `RemoteZipReader` dan `RemoteRarReader` membaca direktori pusat / header arsip jarak jauh menggunakan HTTP `Range` request.
* `LocalZipStreamServer` menyajikan stream video ke Media3 secara lokal. Arsip RAR mode *Store* (`-m0`) di-stream pure Kotlin tanpa cache disk, sedangkan RAR terkompresi (`-m1`–`-m5`/solid) menggunakan `RarRollingStreamSession` dan `RarArchiveBridge` (`libsuzu_rar_jni.so`).

### 4.4. Smart Music, Audio Queue & Ogg-Opus Pipeline (`music/` & `service/PlaybackService.kt`)
* **`MusicSearchClient` & `SmartRadioEngine`:** Menggabungkan pencarian *Songs* YouTube Music (`WEB_REMIX`, fallback `NewPipeExtractor`) dan mode `YOUTUBE_GENERAL`, ekspansi **URL Playlist/Channel YouTube** (`YouTubeScraper.isCollectionUrl` + oEmbed metadata), **Deezer** (pencocokan ISRC + Artist Radio + Related Artists), dan **MusicBrainz ISRC ➔ ListenBrainz Labs** (`similar-recordings`). Kurasi menyaring versi *live/karaoke/vocals removed/slowed/nightcore/cover* (di mode studio), menghilangkan prefiks nama artis ganda pada judul (`stripLeadingArtistFromTitle` / `formatUniqueTrackDisplayTitle`), menerapkan *artist cooldown*, boost multi-seed, dan mengecualikan artis yang diblokir di [`MusicRadioRepository`](app/src/main/java/com/suzu/downloader/data/repository/MusicRadioRepository.kt) (`filesDir/suzu_music_radio.json`).
* **Multi-Track Audio Queue, Spectrum DSP & Playback Hardening (`PlaybackService` & `MusicHubScreen`):** Mengelola antrean `AudioQueueItem` (*Play Now*, *Play Next*, *Auto-Next*, *Infinite Radio*, `shuffleQueue()`, `AudioRepeatMode` `OFF`/`ALL`/`ONE`/`SELECTED` dengan konfigurasi ulangi `1×`/`2×`/`3×`/`∞`, serta `QueueForwardingPlayer` untuk kontrol notifikasi & Bluetooth). Menggunakan `TeeAudioProcessor` (`SpectrumAudioBufferSink`) untuk analisis PCM **24-band Goertzel** real-time dengan *bass-kick surge*, mengutamakan file lokal offline + *lazy-resolve* URL YouTube, menjaga ketahanan koneksi dengan `WAKE_LOCK` + `C.WAKE_MODE_NETWORK`, `DefaultLoadControl` (`20s–120s`), `DefaultLoadErrorHandlingPolicy(6)`, dan auto-recovery posisi terakhir saat `onPlayerError` (perpindahan jaringan), serta berhenti otomatis saat aplikasi ditutup (`onTaskRemoved` / `MainActivity.onDestroy`).
* **UI Hybrid Musik & Pemutar Media Bawaan:** `MusicHubScreen` menyediakan 3 gaya Now Playing (`MusicPlayerStyle`: `SPOTLIGHT`, `DISC_CASE` dengan aset `cd_jewel_case_overlay.png` + *star spindle hub*, dan `COMPACT`), modal `SpotlightFocusOverlay`, judul *marquee*, drag-and-drop antrean dengan *edge auto-scroll*, auto-focus item aktif, dan konfirmasi aksi batch. Pada `MediaViewerScreen` (`AudioPlayerSlide`), pemutar audio menampilkan cover art + embedded album art via `MediaMetadataRetriever` serta kontrol *Repeat*.
* **Lossless Ogg-Opus Remux & YouTube Chunking:** Pada `DownloadWorker` + `AudioExtractor`, pilihan format Opus YouTube (WebM) di-remux *lossless* via `MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG` pada Android 10+ (dengan fallback transkode AAC `.m4a` + sinkronisasi MIME type & cleanup file sisa jika remux gagal). `MultiThreadDownloadEngine` memakai `YOUTUBE_MIN_CHUNK_SIZE = 256 KB` agar file audio YouTube kecil (`< 4 MB`) tetap diunduh paralel multi-thread.

---

## 🔒 5. Keamanan, Privasi & Storage

* **Isolasi Proses `:auth`:** `LoginActivity` berjalan pada `android:process=":auth"`. Ketika `SuzuApplication.onCreate()` mendeteksi proses `:auth`, aplikasi hanya memanggil `WebView.setDataDirectorySuffix("auth")` dan melewati inisialisasi Room/NewPipe, lalu membersihkan cookie WebView saat selesai.
* **Enkripsi Kredensial:** `SecureCryptoHelper` mengenkripsi password proxy, API key Cobalt kustom, dan session cookies platform menggunakan Android Keystore AES-GCM.
* **Scoped Storage & Vault:** Unduhan standar ditulis ke folder staging cache privat lalu dipindah ke `MediaStore` publik (`IS_PENDING = 1 -> 0`) atau folder SAF kustom. Item Vault disimpan terpisah di penyimpanan privat aplikasi dengan opsi kunci biometrik.
* **Two-Way Sync & Recovery Thumbnail:** `MediaRecoveryScanner` dan `PersistentHistoryIndex` menjaga sinkronisasi antara database Room dan file fisik di storage (termasuk menyimpan dan memulihkan `thumbnailUrl` YouTube pasca-reinstall).

---

## 🚀 6. Build System & CI/CD

* **Gradle Kotlin DSL & Version Catalog:** `app/build.gradle.kts` dan `gradle/libs.versions.toml` dengan `ndk.abiFilters` dikunci ke 64-bit (`arm64-v8a`, `x86_64`).
* **GitHub Actions:**
  * [`.github/workflows/ci.yml`](.github/workflows/ci.yml): Menjalankan `./gradlew lintDebug`, `./gradlew testDebugUnitTest`, dan `./gradlew assembleDebug` pada branch `main`/`master`.
  * [`.github/workflows/release.yml`](.github/workflows/release.yml): Membangun `assembleRelease`, menghasilkan checksum SHA-256, dan memublikasikan rilis saat tag `v*` di-push.
