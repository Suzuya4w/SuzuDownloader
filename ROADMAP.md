# 🗺️ Implementation Roadmap & Gap Analysis: Suzu Downloader

This document tracks the architecture gap analysis against [architecture.md](architecture.md) and the phased implementation roadmap. Each completed milestone is marked `[x]`.

---

## 📊 1. Architecture Gap Analysis Matrix

| `architecture.md` Section | Feature / Component | Status | Notes |
| :--- | :--- | :---: | :--- |
| **Sec 1 & 3: Invisible App** | OS Share Intent & Quick Direct Reply Notification | ✅ Complete (100%) | `ShareHandlerActivity`, `DirectReplyReceiver`, `QuickDownloadTileService`, and `StandbyService` deliver The Invisible App flow. |
| **Sec 2: Tech Stack** | Kotlin, Compose, Room, WorkManager, OkHttp, Jsoup, MediaStore | ✅ Complete (100%) | Fully integrated with manual DI (`AppContainer`). |
| **Sec 4: Notification Architecture** | Notification Grouping: IDLE, ACTIVE, COMPLETED | ✅ Complete (100%) | `DownloadNotificationManager` with Direct Reply and Quick Actions. |
| **Sec 5: Permissions** | `INTERNET`, `WAKE_LOCK`, `POST_NOTIFICATIONS`, `READ_MEDIA_*`, `WRITE_EXTERNAL_STORAGE` | ✅ Complete (100%) | Declared in `AndroidManifest.xml` including foreground services and `WAKE_LOCK` playback. |
| **Sec 6: Edge Cases** | Private/invalid URL handling, offline auto-resume | ✅ Complete (100%) | User feedback via Toast/Snackbar and WorkManager exponential backoff constraints. |
| **Sec 7: Compose UI** | `HomeScreen` (SearchBar, Grid/List, Cards, Badges) & `SettingsScreen` | ✅ Complete (100%) | Connected to ViewModels and DataStore persistence. |
| **Sec 8: Scraper Engine** | Strategy Pattern (`InstagramScraper`, `TikTokScraper`, `XScraper`, etc.), `MediaItem` | ✅ Complete (100%) | Strategy Pattern, `MediaItem`, `ScraperFactory`, and `MultiThreadDownloadEngine` active. |
| **Sec 9: Room & MediaStore** | `DownloadHistoryEntity`, Room DAO/DB, Scoped Storage staging | ✅ Complete (100%) | Room DB v6, DAO, Repository, and two-way MediaStore/SAF sync. |
| **Sec 10: MVVM Architecture** | `HomeViewModel`, `SettingsViewModel`, DataStore & UDF | ✅ Complete (100%) | Full reactive StateFlow / SharedFlow architecture. |
| **Sec 12: Networking** | OkHttp Interceptors (User-Agent rotation, retry, timeout, DoH, Proxy) | ✅ Complete (100%) | `UserAgentInterceptor`, `InMemoryCookieJar`, `RetryInterceptor`, `NetworkClientProvider`, Thread Budget Policy. |
| **Sec 13: CI/CD & Build** | Version Catalog, Kotlin DSL, GitHub Actions Workflows | ✅ Complete (100%) | `ci.yml` (lint + unit tests + debug APK) and `release.yml` (SHA-256 + GitHub Releases). |

---

## 🎯 2. Phased Implementation Roadmap

---

### 🟢 PHASE 1: Dependencies, Gradle Setup & System Permissions (COMPLETED ✅)
- [x] **1.1. Version Catalog (`gradle/libs.versions.toml`):** KSP, Room, WorkManager, OkHttp, Jsoup, and DataStore Preferences.
- [x] **1.2. Build Scripts (`build.gradle.kts` & `app/build.gradle.kts`):** Configured Kotlin Compose, KSP, and release signing support.
- [x] **1.3. Android Manifest (`AndroidManifest.xml`):** Declared network, media, notification, foreground service, and `ACTION_SEND` share intent filters.

---

### 🟢 PHASE 2: Data Layer & Media Storage (Room & MediaStore) (COMPLETED ✅)
- [x] **2.1. Room Entity (`DownloadHistoryEntity.kt`):** Persists download metadata, media URI, source URL, and vault status.
- [x] **2.2. Room DAO & Database (`DownloadHistoryDao.kt`, `AppDatabase.kt`):** Flow queries and schema migrations up to v6.
- [x] **2.3. Repository & Scoped Storage (`DownloadRepository.kt`, `MediaStoreManager.kt`):** Private staging with `IS_PENDING = 1 -> 0` MediaStore publishing and automatic temp cleanup.

---

### 🟢 PHASE 3: Presentation Layer & MVVM Refactoring (COMPLETED ✅)
- [x] **3.1. `HomeViewModel.kt` & `HomeUiState.kt`:** Unidirectional Data Flow connected to Room and WorkManager.
- [x] **3.2. `HomeScreen.kt` & `SettingsViewModel.kt`:** Theme, language, standby notification, and history management persisted via DataStore.

---

### 🟢 PHASE 4: Scraper Engine, Multi-Thread Downloader & Network Layer (COMPLETED ✅)
- [x] **4.1. Media Model & Network Layer:** `MediaItem`, `UserAgentInterceptor`, `InMemoryCookieJar`, and `RetryInterceptor`.
- [x] **4.2. URL Routing & Scrapers:** `PlatformDetector`, `ScraperFactory`, and 14+ platform scrapers (`Instagram`, `Facebook`, `TikTok`, `X`, `YouTube`, `Reddit`, `Pinterest`, `DirectLink`, etc.).
- [x] **4.3. Multi-Thread Segmented & HLS/DASH Engines:** `MultiThreadDownloadEngine` (byte-range parallel chunks, `.suzu_meta` resume checkpoints, anti-429 CDN throttling) & `HlsDownloadEngine` (RFC 8216, fMP4, `AES-128`, audio remux).
- [x] **4.4. Unit Tests:** `PlatformDetectorTest`, `MultiThreadDownloadEngineTest`, `DirectLinkScraperTest`.

---

### 🟢 PHASE 5: Background Download Manager (`WorkManager` Orchestrator) (COMPLETED ✅)
- [x] **5.1. `DownloadWorker.kt` & `QueueOrchestrator`:** Concurrency limits, carousel splitting, temp-to-MediaStore finalization, and Room persistence.
- [x] **5.2. Network Constraints & Retry Policy:** `NetworkType.CONNECTED` with exponential backoff.

---

### 🟢 PHASE 6: Notification Architecture & "The Invisible App" (COMPLETED ✅)
- [x] **6.1. Notification Grouping (`DownloadNotificationManager.kt`):** IDLE standby, ACTIVE progress/cancel, and COMPLETED open/share notifications.
- [x] **6.2. Direct Reply, Share Handler & Standby Service:** `DirectReplyReceiver`, `ShareHandlerActivity`, `StandbyService`, and `QuickDownloadTileService`.

---

### 🟢 PHASE 7: CI/CD Pipeline & APK Releases (COMPLETED ✅)
- [x] **7.1. CI Workflow (`.github/workflows/ci.yml`):** Automated `lintDebug`, `testDebugUnitTest`, and `assembleDebug`.
- [x] **7.2. Release Workflow (`.github/workflows/release.yml`):** Automated `assembleRelease`, SHA-256 checksums (`.apk.sha256` & `checksums.txt`), and GitHub Releases publishing on `v*` tags.

---

### 🟢 PHASE 8: v1.1 Enhancements & Public Repo Readiness (COMPLETED ✅)
- [x] **8.1. Documentation & GPLv3 License:** `README.md` and `LICENSE`.
- [x] **8.2. Active Downloads Card (`ActiveDownloadCard.kt`):** Live progress cards with cancel action on `HomeScreen`.
- [x] **8.3. Native Audio Extractor (`AudioExtractor.kt`):** Lossless native `MediaExtractor`/`MediaMuxer` M4A/Opus extraction to `Music/SuzuDownloader`.
- [x] **8.4. In-App Update Checker (`UpdateChecker.kt`):** GitHub Releases version check and APK download/install flow in `SettingsScreen`.
- [x] **8.5. In-App Media Player (`MediaViewerScreen` & `PlaybackService`):** Powered by **Jetpack Media3 (ExoPlayer)** + **NextLib FFmpeg**.

---

### 🟢 PHASE 9: Browser Sniffer, Rust Adblock, Archive Streaming, Vault & Hardening (COMPLETED ✅)
- [x] **9.1. In-App Browser, `WebMediaSniffer` & Brave Adblock JNI (`suzu-adblock-jni`):** Multi-tab `BrowserActivity`, `StreamUrlResolver`, Rust `adblock` crate, and `AdblockUpdateWorker`.
- [x] **9.2. ZIP & RAR Archive Streaming (`suzu-rar-jni`):** `RemoteZipReader`, `RemoteRarReader`, `LocalZipStreamServer`, `RarRollingStreamSession`, and native `libarchive` fallback.
- [x] **9.3. Privacy, Private Vault & `:auth` Isolation:** Biometric `VaultManager`, Keystore AES-GCM `SecureCryptoHelper`, and isolated `:auth` `LoginActivity`.
- [x] **9.4. Extended Scrapers, DoH/Proxy & 64-bit Parity:** `Threads`, `Bluesky`, `SoundCloud`, `Bandcamp`, `Twitch`, `Dailymotion`, `Vimeo`, file hosters, DoH, HTTP/SOCKS5 proxy, Speed Limiter, custom Cobalt/Invidious instances, 64-bit ABI filtering, and localization parity tests.

---

### 🟢 PHASE 10: Audio Playback Hardening, Lossless Ogg-Opus & Smart Music Radio (COMPLETED ✅)
- [x] **10.1. `PlaybackService` Hardening, Mini-Player & Lossless Ogg-Opus Remux:** Fixed foreground service lifecycle, added `AudioMiniPlayerBar`, Android 10+ lossless Ogg-Opus remux, and `YOUTUBE_MIN_CHUNK_SIZE = 256 KB`.
- [x] **10.2. Smart Radio Engine & Taste Persistence:** `MusicSearchClient`, `SmartRadioEngine`, `MusicRadioRepository`, and unit tests.
- [x] **10.3. Multi-Track Audio Queue & Initial Music Hub UI:** `playQueue`, `playNext`, Auto-Next, Infinite Radio, and `QueueForwardingPlayer`.

---

### 🟢 PHASE 11: `MusicHubScreen` Evolution, Goertzel DSP, Repeat Modes, Intro & Resilience (COMPLETED ✅)
- [x] **11.1. Hybrid `MusicHubScreen`, Themes & Queue UX:** 3 themes (*Spotlight*, *CD Jewel Case*, *Compact*), `SpotlightFocusOverlay`, marquee titles, and drag-and-drop queue reordering.
- [x] **11.2. Real-Time 24-Band Spectrum & Repeat Controls:** `SpectrumAudioBufferSink` Goertzel DSP, `shuffleQueue()`, and 4 `AudioRepeatMode` modes (`OFF`, `ALL`, `ONE`, `SELECTED` with `1×`/`2×`/`3×`/`∞`).
- [x] **11.3. YouTube General Search, Playlist Import & Cover Art Recovery:** Dual search modes, YouTube Playlist/Channel URL import, and `MediaRecoveryScanner` thumbnail restoration.
- [x] **11.4. First-Launch Intro & Network/Bluetooth Resilience:** `SignatureIntroOverlay`, `WAKE_LOCK`, `C.WAKE_MODE_NETWORK`, `DefaultLoadControl` (`20s–120s`), mid-track error recovery, and stop-on-app-close.

---

### 🟢 PHASE 12: Dynamic Island Player, Universal Sniffer, Video Resume & DSP Tuning (COMPLETED ✅)
- [x] **12.1. Dynamic Island Player & `SleekMusicSeekBar`:** `DynamicIslandPlayerContainer` (3 GPU-morphed states), `DynamicIslandMiniPlayer`, and `durationHintMs` seekbar continuity.
- [x] **12.2. 1024-Sample DSP Tuning, Studio Search & Queue Undo:** `SpectrumAnalyzer` 3-zone normalization + spectral-flux punch, `rankStudioResults`, **Refresh Studio**, `QueueUndoSnapshot`, and localization parity verification.
- [x] **12.3. Universal Cross-Tab Media Sniffer:** Cross-tab stream aggregation (`otherTabsMedia + cachedSnifferItems`) and `SnifferCacheRepository.clearExceptUrls`.
- [x] **12.4. Resume Watching (`VideoPlaybackPositionRepository`):** 30-day TTL, 40-entry cap, token-stripped stream keys, and `VideoResumeMode` (`ASK_PILL`, `AUTO_RESUME`, `OFF`).

---

### 🟢 PHASE 13: Synced Lyrics, Split Audio Mixer, Hybrid Grouping, Direct Archive Streaming & Hardening (COMPLETED ✅)
- [x] **13.1. Split Audio Mixer & Synced LRC Lyrics (`LRCLIB`):** `AudioMixerBottomSheet`, `LyricsClient`/`TrackLyricsPanel` with latency compensation, multi-version picker, persistent per-track offsets, and long-press snap-sync.
- [x] **13.2. Locale-Aware Music Search & Native YTM Radio:** `gl`/`hl` requests, original creator priority, and native `RDAMVM`/`RD` playlist radio.
- [x] **13.3. Hybrid Sniffer Grouping & Direct `.zip`/`.rar` Streaming:** `SnifferMediaGrouper`, *Instant Stream Playlist*, and direct **`▶ Play Archive`** / **`+ Queue`** actions.
- [x] **13.4. Grouped Watch Queue & Whole-Folder Reordering:** Persistent **By Series** vs **Flat List** modes, `preserveGroupOrder = true`, and `▲`/`▼` folder block reordering (`reorderGroupBlocks`).
- [x] **13.5. Bottom Sheet Gesture, Seek Overlay & Adblock Hardening:** `BottomSheetNestedScroll` fix, monotonic double-tap seek HUD counters, and parallel `BraveAdblockManager` filter downloads.

---

### 🟢 PHASE 14: Smart Radio & Music Hub Evolution, Anime Subtitles & RAR Stream Hardening (COMPLETED ✅)
- [x] **14.1. Native YTM Radio Overhaul:** `continuationToken`, `RadioMood` tuner chips, *Related* tab, optional `SAPISIDHASH` cookie auth, record-label deduplication, and quick-skip/full-play signals.
- [x] **14.2. Artist & Album Exploration + TikTok Audio:** `ArtistProfileSection`, `AlbumDetailSection`, multi-artist links, and TikTok audio metadata extraction + *"Search full version on YT Music"*.
- [x] **14.3. Liked Songs, Playlist CRUD, Share & Stats for Nerds:** `SavedCollectionDetailSection`, `Save to Playlist` dialog, Android Share Sheet, and live `getActiveAudioStats()`.
- [x] **14.4. RAR Rolling Stream Hardening:** `validateRangeHttpResponse`, non-active episode preload throttling (`HTTP 503`), 2-session LRU retention, and 3-minute grace period.
- [x] **14.5. Anime-Style Subtitles:** `SubtitleStylePreset` (`OUTLINE` default) & `SubtitleSizePreset` live pickers in *Audio & Subtitle*.

---

### 🟢 PHASE 15: PC/Laptop RAR Relay v2, Progressive MKV Seeking, Crash-Safe ASS & Marathon/Fast-Pull (COMPLETED ✅)
- [x] **15.1. PC Companion RAR Relay Hardening:** `active_streams` eviction protection, 30-min idle TTL, 2-burst UDP discovery, 45s heartbeat, up to 10× LAN resume, and `Proxy.NO_PROXY` loopback isolation.
- [x] **15.2. Progressive MKV Cluster Seeking & Crash-Safe Subtitles:** `MkvProgressiveClusterIndex`, `MkvClusterScanner`, `ProgressiveMkvExtractor`, `safeSeekTo()` bounds, and `SafeSubtitleParserFactory` (Media3 1.5.1 ASS fix).
- [x] **15.3. RAR Cache & Marathon Strategies + 1-Tap Save:** `RarStreamStrategy` (`STREAMING`, `MARATHON_PRELOAD`, `PC_FAST_PULL`) and `saveRollingEpisodeToStorage()`.

---

### 🟢 PHASE 16: Spotlight Exit Transitions, Playlist Drag-Reorder, Link Parity & File Rename (COMPLETED ✅)
- [x] **16.1. Smooth Spotlight Exit Transitions (`MusicHubScreen`):** Outer `AnimatedVisibility` backdrop fade + card scale with `lastSpotlightState` snapshot.
- [x] **16.2. Drag-and-Drop Reordering for Playlists & Liked Songs (`MusicRadioRepository`, `MusicHubScreen`):** `SectionDragReorderState` with `≡` handle, haptics, and edge auto-scroll.
- [x] **16.3. Unified Open Link Behavior (`MediaViewerHelper`, `MainActivity`, `MediaViewerActivity`):** Local media opens externally via `ACTION_VIEW`; online streams open in `BrowserActivity`.
- [x] **16.4. In-App File Rename & External Rename Sync (`MediaStoreManager`, `VaultManager`, `HomeViewModel`):** Extension-safe `RenameFileDialog`, Android 10/11+ `createWriteRequest` flow, and automatic external rename detection.

---

### 🟢 PHASE 17: Cast to PC Companion (`mpv` / `VLC` / Web Player), Native Playlists & Wake Sync (COMPLETED ✅)
- [x] **17.1. PC Companion Cast Engine v3 (`suzu-rar-relay`):** Auto-detection of `mpv` (including Windows portable & Registry), `VLC`, and `/cast` Web Player (`hls.js`), IPC/HTTP control, `proxy_cast_stream` with HLS rewrite & direct ZIP/RAR slices, and progressive Cast headers.
- [x] **17.2. Native Playlist Cast, Lazy RAR & Multi-File LAN Server (`LocalLanMediaServer`, `RarRelayClient`, `PcCastBottomSheet`):** `/api/cast/playlist/<id>.m3u`, `exposePlaylistForLan` with WakeLock/WifiLock, Direct PC-to-Internet routing, and lazy `rarMeta` extraction.
- [x] **17.3. Two-Way Sync & Wake-from-Sleep Recovery (`MediaViewerScreen`, `RarRelayClientTest`):** `ON_RESUME` 3× Wi-Fi retry recovery, `rememberSaveable` session state, `VideoPlaybackPositionRepository` progress persistence, and Cast parsing unit tests.

---

### 🟢 PHASE 18: Unified Sleep Timer, PC Cast Sub/Audio/Speed Controls & Full Backup v2 Completion (COMPLETED ✅)
- [x] **18.1. Unified Sleep Timer (`SleepTimerBottomSheet`, `PlaybackService`, `MusicHubScreen`, `MediaViewerScreen`):** `SleepTimerState` countdown based on `SystemClock.elapsedRealtime()` with gentle volume fade-out, `+5 min`, and *"End of current track/episode"* across Music, Video, and PC Cast.
- [x] **18.2. PC Cast Speed, Subtitle & Audio Track Controls (`cast_manager.py`, `RarRelayClient`, `PcCastBottomSheet`, `MediaViewerScreen`):** Live `track-list` & `speed` polling in `mpv`/`VLC`/`/cast` and interactive pickers on `PcCastRemoteOverlay`, verified in `RarRelayClientTest`.
- [x] **18.3. Full Backup JSON v2 Video Resume (`HistoryBackupManager`, `VideoPlaybackPositionRepository`, `HistoryBackupJsonTest`):** Added `reloadFromDisk` and included `video_resume_positions.json` (`videoResumePositions`) in full export/import.

---

### 🟢 PHASE 19: Codebase Modularization, About Sheet & Update Checker Hardening (COMPLETED ✅)
- [x] **19.1. Large-File Modularization:** Split `MusicHubScreen.kt` (`ui/screens/music/MusicNowPlayingCards.kt`, `MusicExploreSections.kt`, `MusicTrackRows.kt`), `MediaViewerScreen.kt` (`ImageCarouselSlide.kt`, `AudioPlayerSlide.kt`, `ViewerDialogs.kt`), and `suzu-rar-relay/relay.py` (`rar_engine.py`, `cast_manager.py`).
- [x] **19.2. About Sheet & In-App Update Hardening (`SettingsDialogs`, `SettingsScreen`, `UpdateChecker`, `MainActivity`):** Added `AboutAppBottomSheet` (version, ABI, GPLv3, privacy card, GitHub links, OSS attributions), pre-release semver parsing, signed-release APK selection priority, scrollable release notes with package size display, and automatic install resumption on `ON_RESUME` after granting *Install unknown apps*.
- [x] **19.3. Slow PC Relay Detection & 1-Tap Phone Buffering Switch (`RarRelayClient`, `LocalZipStreamServer`, `MediaViewerScreen`):** Added `SlowRelaySpeedMonitor` (6s warmup, 8s window `< 150 KB/s` threshold with `>= 300 KB/s` recovery), real-time speed display in the buffering HUD, and `switchRollingSessionToDevice()` wired to a 1-tap *Use Phone* chip, verified via `RarRelayClientTest`.

---

### 🟢 PHASE 20: R8 VerifyError Hardening, Full EN/ID Localization, Audio Player Polish & Playlist Backup Suite (COMPLETED ✅)
- [x] **20.1. R8 Register-Allocator Hardening (`VideoPlayerOverlays`, `MediaViewerScreen`, `DownloadWorker`, `proguard-rules.pro`):** Extracted `VideoPlayerSlide` overlays/sheets into `VideoPlayerOverlays.kt` with `VideoPlayerControlsState`/`Callbacks` + `-keep,allowobfuscation` rule preventing R8 single-caller inlining and ART `Long (Low Half) -> if-nez` `VerifyError`; split `DownloadWorker.doWork` into 5 focused `suspend` helpers (`resolveInitialMediaItem`, `runSingleEngineDownload`, `postProcessAudioOnlyFile`, `downloadAndMuxSeparateAudio`, `notifyDownloadCompleted`).
- [x] **20.2. Full EN/ID Localization Parity (`AppStrings`, `strings.xml`):** Added unit-test-safe `AppStrings` accessor, synchronized `values-id` and `values-in` to 100% parity (1,284 keys), and localized hardcoded UI, player RAR/zoom, ViewModel, scraper, download engine, and streaming error/format strings.
- [x] **20.3. Audio Player Top Bar & Touch Isolation (`AudioPlayerSlide`, `MediaViewerScreen`, `MainActivity`):** Moved secondary audio player actions into an overflow `DropdownMenu` so `"Audio Player"` / `"Pemutar Audio"` never wraps vertically, and added pointer-event consumption on full-screen viewer overlays to eliminate background click-through to `HomeScreen`.
- [x] **20.4. Standalone Music Playlist Backup, `.m3u8`/`.txt` Import, Auto-Backup Snapshot & Offline Sync (`MusicPlaylistBackupManager`, `MusicRadioRepository`, `HistoryBackupManager`, `MusicHubScreen`, `MusicExploreSections`):**
  - Export/import JSON playlists (all playlists + Liked Songs, single playlist, Liked Songs, or Full Backup v2) with **Merge vs Replace** and **Smart `localUri` Re-link** (also upgraded in `HistoryBackupManager` full restore).
  - Export Extended **`.m3u8`**, **Share Tracklist (Text)**, **Copy Tracklist (Bulk-Ready)**, and auto-detected `.json`/`.m3u`/`.m3u8`/`.txt` import (resolving plain-text tracklists directly into a saved playlist via `SmartRadioEngine.resolveBulkQueries`).
  - Debounced **Auto-Backup Snapshot** (`suzu_music_playlists_auto.json`) to `Download/SuzuDownloader` (Scoped Storage `MediaStore.Downloads` / legacy) + custom SAF folder with empty-library overwrite protection, 1-tap **Restore Now** banner on empty library, and manual **Backup Now / Restore Snapshot** controls.
  - Automatic **offline `localUri` sync** (`syncLocalUrisWithHistory`) after 1-click playlist batch downloads + live offline counters (`X/Y offline` / `All offline`), verified via `MusicPlaylistBackupTest`.
- [x] **20.5. Song Identification via Google Sound Search Intent (`MusicSearchHelper`, `MusicSearchHeadsetDialog`, `PlaybackService`, `MediaViewerScreen`, `AudioPlayerSlide`, `MusicHubScreen`):**
  - Delegated **Identify Song** ("Kenali Lagu") action in Video Player, Audio Player Slide, and Music Hub overflow menus using `com.google.android.googlequicksearchbox.MUSIC_SEARCH` (without `FLAG_ACTIVITY_NEW_TASK`, API key, or `RECORD_AUDIO`) with Android 11+ `<queries>` visibility and automatic Shazam (`com.shazam.android`) fallback.
  - Preserves `AudioMixMode` preference via `PlaybackService.setSearchingMusicMode()`, suppresses Auto-PiP & `ON_STOP` pauses while listening, detects active wired/USB/Bluetooth/BLE headsets (`getAudioDevicesForAttributes` on API 33+ with "Continue Anyway" dialog for Bluetooth speakers), and auto-pauses background playback once Google/Shazam releases the microphone (`AudioRecordingCallback` + 500 ms debounce + cross-ROM fallback timeout), verified via `MusicSearchHelperTest`.
- [x] **20.6. Local Photo Viewer (Slideshow & Vault Copy) + Local Music Playlists, Pinned Folders & Smart Radio (`LocalMediaScanner`, `ImageCarouselSlide`, `VaultManager`, `LocalMusicFolderCard`, `MusicRadioRepository`, `PlaybackService`, `HomeScreen`, `MusicHubScreen`):**
  - Expanded local media picker (`OpenMultipleDocuments` + `OpenDocumentTree`) and `MediaViewerActivity` `ACTION_VIEW` intent filters to support local photos (`image/*` including `.heic`/`.avif`/`.webp`), multi-select photo galleries, and photo folders alongside videos and archives.
  - Upgraded `ImageCarouselSlide` with a 4-second **Slideshow Mode** (auto-pauses on tap/zoom, runs alongside `PlaybackService` audio), adaptive large-gallery counter pill, and 1-tap **Copy to Private Vault** (`VaultManager.copyUriToVault`).
  - Routed local audio files/folders straight into `PlaybackService.playQueue` + `MusicHubScreen` with instant filename-parsed playback, non-blocking background ID3 metadata enrichment (`PlaybackService.updateQueueItemsMetadata`), persistent **Linked Local Music Folders** (`LinkedLocalMusicFolder`), **Smart Radio seeded from local folders/tracks**, and 1-tap **Save Folder as Playlist**, verified via `LocalMediaScannerTest`.
- [x] **20.7. Browser Bookmarks Auto-Backup, 1-Tap Restore & JSON/HTML Export-Import (`BrowserBookmarkBackupManager`, `BrowserBookmarkRepository`, `BrowserBookmarksSheet`):**
  - Added debounced (800 ms) **Auto-Backup Snapshot** (`Download/SuzuDownloader/suzu_browser_bookmarks_auto.json` + custom SAF folder, enabled by default with empty-overwrite protection), 1-tap **Restore Now** banner when empty, and **JSON / Netscape Bookmark HTML** export plus auto-detected JSON/Full Backup/HTML/plain-text import with Merge/Replace dialog, verified via `BrowserBookmarkBackupManagerTest`.
- [x] **20.8. TikTok Live Photo (`.mp4`) & Android Motion Photo (`*_MP.jpg`) Support (`MotionPhotoMuxer`, `TikTokScraper`, `DownloadWorker`, `DownloadPostProcessor`, `AudioExtractor`, `SettingsScreen`, `HomeViewModel`):**
  - Extracted per-slide `live_images` MP4 clips from TikWM API & TikTok rehydration JSON, exposing batch and per-slide **Motion Photo (`*_MP.jpg`)**, **Live Clip (`.mp4`)**, **Live Clip + Music (`.mp4`, audio auto-trimmed to clip duration in `AudioExtractor`)**, static **Photo (`.jpg`)**, and **Audio** options in preview.
  - Added configurable **Default Live Photo Format** (`LivePhotoDownloadMode`: `MOTION_PHOTO` default / `VIDEO_ONLY` / `VIDEO_WITH_MUSIC`) in Settings, consistently applied to both direct Share / Quick Tile multi-slide downloads (`DownloadPostProcessor.applyLivePhotoDownloadMode`) and Unified Preview pre-selection.
  - Built `MotionPhotoMuxer` generating hybrid **Google Motion Photo v1 (`GCamera:MicroVideo`) + v2 (`Container:Directory`)** XMP APP1-injected `*_MP.jpg` files compatible with Google Photos and native Android galleries, plus built-in **Motion Photo preview playback** in `ImageCarouselSlide` (auto-detecting Google/Samsung/Xiaomi/Suzu Motion Photos via `extractMotionVideoToCache`, tap `Motion` pill or long-press photo to play embedded MP4 seamlessly over the still frame), verified via `MotionPhotoMuxerTest` & `TikTokScraperTest`.
- [x] **20.9. VideoPlayerSlide R8 Modularization & Identify Song Quick Settings Tile (`VideoPlayerState`, `VideoPlayerEffects`, `VideoPlayerSurfaceAndModals`, `MusicSearchTileService`, `MusicSearchTileHandlerActivity`, `proguard-rules.pro`):**
  - Refactored the monolithic `VideoPlayerSlide` into `@Stable class VideoPlayerState` + `VideoPlayerEffects.kt` + `VideoPlayerSurfaceAndModals.kt` with `-keep,allowobfuscation` rules in `proguard-rules.pro`, reducing R8 release DEX pressure from **290 registers (12,528 code units) ➔ 141 registers (3,799 code units)** and eliminating ART `Long (High Half) -> if-eqz/if-nez` `VerifyError`.
  - Added **Identify Song ("Kenali Lagu") Quick Settings Tile** (`MusicSearchTileService` + isolated-task translucent `MusicSearchTileHandlerActivity`) to launch Google Sound Search (with Shazam fallback) from any screen while preserving `PlaybackService` background audio focus bypass when Suzu's music player is active.
- [x] **20.10. Zero-Bloat Quick Media Convert & Animated GIF/WebP Support (`QuickMediaConverter`, `AnimatedGifEncoder`, `QuickConvertBottomSheet`, `SuzuApplication`, `HomeScreen`, `ImageCarouselSlide`):**
  - Added contextual **Quick Convert (`Konversi…`)** in History cards (`DownloadHistoryCard`/`DownloadHistoryListItem`) and Photo Viewer (`ImageCarouselSlide`) with a **live looping clip/photo preview** (`ExoPlayer` segment loop + mute toggle & smooth `TextureView` Motion Photo crossfade with pre-end dissolve) supporting **Video ➔ Android Motion Photo (`*_MP.jpg`)** with negative-PTS-safe lossless clip trimming, `3s`/`5s`/`10s`/`15s`/`30s`/`Full` presets + **`2–60s` custom duration slider**, toggleable **Custom Cover Photo (Key Photo)** mode (Off = opening frame; On = `Start`/`Middle`/`End` presets + custom frame scrubber with live thumbnail preview writing accurate `MotionPhotoPresentationTimestampUs`), **Video ➔ Animated GIF89a (`.gif`)** via pure-Kotlin LZW + Floyd-Steinberg dithering encoder (`AnimatedGifEncoder`, 360p/480p & **`2–10s` custom duration slider**), **Video ➔ Audio (`.m4a`/`.ogg`)**, **Motion Photo ➔ `.mp4` or Still `.jpg`**, and **Photo Format Convert (`JPG`/`PNG`/`WebP`)**, auto-saving to Scoped Storage/SAF & History, verified via `AnimatedGifEncoderTest`.
  - Added `coil-gif` (`ImageDecoderDecoder` on API 28+ / `GifDecoder` fallback on API 26–27) in `SuzuApplication.newImageLoader()` and narrowed `MediaStoreVideoThumbnailFetcher` strictly to video URIs so Animated GIF & Animated WebP play smoothly and full-resolution photos stay sharp across `ImageCarouselSlide`, Quick Convert preview, and History thumbnails.
- [x] **20.11. Selectable In-App Browser Search Engine (`BrowserSearchEngine`, `UserPreferencesRepository`, `BrowserActivity`, `SettingsScreen`):**
  - Added selectable **Browser Search Engine** (`DuckDuckGo` default, `Brave Search`, `Startpage`, `Bing`, `Google`) accessible via a 1-tap search icon in the Browser address bar and in Settings, automatically updating homepage, new tabs, and omnibox queries without hitting Google WebView sign-in walls.
- [x] **20.12. Photo & Multi-Photo Slideshow + Music to MP4 (with YouTube/TikTok Search, Local Folders & Audio Trimmer) (`PhotoMusicVideoEncoder`, `QuickConvertMusicPicker`, `QuickMediaConverter`, `QuickConvertBottomSheet`, `HomeScreen`):**
  - Built native `MediaCodec` (`COLOR_FormatSurface` + EXIF-oriented `Canvas` + deterministic PTS) + `MediaMuxer` H.264/AAC encoder (`PhotoMusicVideoEncoder`) combining either a single static photo or a **Multi-Photo Slideshow (2–25 photos, smooth Canvas Crossfade / Instant Cut transitions, Auto / `9:16` / `1:1` / `16:9` canvas presets, 2-bitmap sliding memory cache, & live crossfade preview)** with trimmed song segments into social-ready `.mp4` videos, plus lossless/transcoded **Audio Trimmer (`.m4a`)** for all audio files in History.
  - Added a 4-source music picker (`QuickConvertMusicPicker`) inside Quick Convert: **Search Online** supporting **YouTube Music Studio**, **YouTube General**, and **TikTok Sound** (direct TikTok video/music link audio extraction via `TikTokScraper.extractAudioMetadata` + viral search + *"Search full song on YT"* shortcut) with **1-tap pre-download stream preview (`▶`/`⏸`)** & **Download & Use** (persisting to `Music/SuzuDownloader` + History and auto-detecting offline matches), **Smart Radio Liked Songs, Saved Playlists, & Linked Local Music Folders** (`MusicRadioRepository` + `LocalMediaScanner`), **Saved Audio**, and **Device Audio File**, paired with a live looping audio preview bar, **custom duration slider (`3s–180s`)**, and **precision time/duration jump controls (`TimePrecisionControlBar`: `-5s`/`-1s`/`+1s`/`+5s` or `±0.1s`/`±0.5s` & direct `mm:ss`/seconds input dialog)** across all Quick Convert sliders (Start Position, Custom Duration, & Custom Cover Frame across Motion Photo, GIF, Photo + Music, and Audio Trimmer), verified via `QuickMediaConverterHelpersTest`.
  - Upgraded audio loudness parity across Video Player (`VideoPlayerState`), Motion Photo viewer (`ImageCarouselSlide`), and Quick Convert previews with explicit `USAGE_MEDIA` `AudioAttributes`, plus **lazy-attach per-effect native EQ (`AudioEffectsController`)** so hardware/Dolby Atmos full-loudness routing stays untouched whenever EQ is disabled.

---

## 📌 Maintenance Guidelines
1. Keep UI composables and relay modules focused and well-separated by responsibility.
2. Ensure every new/modified user-facing string preserves 100% key parity across `values`, `values-id`, and `values-in` (`StringsLocalizationParityTest`).
3. Run `./gradlew testDebugUnitTest lintDebug` (and `python -m py_compile` for `suzu-rar-relay/*.py`) before tagging a new release.
