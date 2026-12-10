# 📱 System Architecture: Suzu Downloader (The Invisible App)

## 📌 1. Project Overview

**Suzu Downloader** is a multi-purpose media downloader and player for Android (`minSdk = 26`, 64-bit ABIs `arm64-v8a` and `x86_64`) designed around **"The Invisible App"** philosophy while providing a comprehensive in-app media hub.

Key pillars:
* **Frictionless Entry Points (Background-first):** OS Share Intent (`ShareHandlerActivity`), Direct Reply notification (`DirectReplyReceiver` + `StandbyService`), Quick Settings Tile (`QuickDownloadTileService` / `QuickTileHandlerActivity`), and home screen widgets (`QuickDownloadWidgetProvider`, `DownloadMonitorWidgetProvider`).
* **Multi-Protocol Download Engines:** Scrapers for 14+ social platforms, `MultiThreadDownloadEngine` (HTTP Byte-Range + persistent `.suzu_meta` resume), `HlsDownloadEngine` (`.m3u8` + `AES-128` + fMP4), and `DashDownloadEngine` (`.mpd`).
* **In-App Browser, Universal Sniffer & Media Player:** Multi-tab WebView with Rust-powered Brave Adblock (`suzu-adblock-jni`, parallel filter download & startup auto-refresh), universal cross-tab stream sniffing (`SnifferCacheRepository`) with hybrid grouping (`SnifferMediaGrouper`, `SnifferGroupComponents`), Media3 + NextLib FFmpeg player (`MediaViewerScreen`, `AudioPlayerSlide`, `ImageCarouselSlide`, `ViewerDialogs`, & `PlaybackService` with `DynamicIslandMiniPlayer`, `AudioMixerBottomSheet`, `AudioEffectsController`, `SleepTimerBottomSheet`, LRCLIB synced lyrics `LyricsClient`/`TrackLyricsPanel`, `SleekMusicSeekBar`, `VideoPlaybackPositionRepository`, 24-band 1024-sample Goertzel `SpectrumAnalyzer`, repeat/shuffle, and multi-track audio queue), Smart Music & Native YTM Radio (`MusicHubScreen` + `ui/screens/music/*`, `SmartRadioEngine`, `MusicSearchClient`), `SignatureIntroOverlay`, and remote ZIP/RAR archive streaming directly from the Sniffer and Watch Queue (`StreamUrlResolver`, `RemoteZipReader`, `RemoteRarReader`, `LocalZipStreamServer`, `suzu-rar-jni`, plus PC Companion `suzu-rar-relay/`).
* **Privacy & Security:** Biometric Private Vault (`VaultManager`), isolated login process (`LoginActivity` on `:auth`), DNS-over-HTTPS (DoH), HTTP/SOCKS5 Proxy, and Android Keystore AES-GCM encryption (`SecureCryptoHelper`).
* **Localization:** `values` (English) plus `values-in` and `values-id` (Indonesian) verified by unit-test XML key parity (`StringsLocalizationParityTest`).

> **APK Size Note:** Because the app bundles Media3 + NextLib FFmpeg, the Rust `adblock` engine (`libsuzu_adblock_jni.so`), and `libarchive` JNI (`libsuzu_rar_jni.so`) for 64-bit ABIs (`arm64-v8a`, `x86_64`), universal release APKs are ~30–42 MB.

---

## 🛠️ 2. Tech Stack & Core Components

* **Language & UI:** Kotlin, Jetpack Compose (Material 3), Coroutines & Flow.
* **Dependency Injection:** Manual DI via [`AppContainer`](app/src/main/java/com/suzu/downloader/di/AppContainer.kt) in [`SuzuApplication`](app/src/main/java/com/suzu/downloader/SuzuApplication.kt).
* **Orchestration & Background Work:** `WorkManager` (`QueueOrchestrator`, `DownloadWorker`, `ScheduleTriggerWorker`, `AdblockUpdateWorker`) & `AlarmManager` (`ScheduleAlarmReceiver`).
* **Data Persistence:** Room Database v6 (`AppDatabase` with `1->6` migrations), `PersistentHistoryIndex`, and Jetpack `DataStore Preferences` (`UserPreferencesRepository`).
* **Media & Storage:** Scoped Storage (`MediaStoreManager`), SAF custom folders, `AudioExtractor` (native `MediaExtractor`/`MediaMuxer`, lossless Ogg-Opus remux on Android 10+ & AAC fallback), Jetpack `Media3`, and `NextLib Media3Ext`.
* **Networking & Parsing:** `OkHttp 4` (DoH, Proxy, `BandwidthLimiter`, `UserAgentInterceptor`, `RetryInterceptor`, `InMemoryCookieJar`), `Jsoup`, `NewPipeExtractor`, and customizable Cobalt/Invidious fallbacks.
* **Native JNI Modules:**
  * `suzu-adblock-jni` (Rust + `adblock` crate) ➔ `libsuzu_adblock_jni.so`
  * `suzu-rar-jni` (C + `libarchive`) ➔ `libsuzu_rar_jni.so`

---

## 🔄 3. Primary User Flows

1. **Direct Reply & Quick Tile:** Users tap the persistent notification action or Quick Settings Tile to enqueue URLs to `QueueOrchestrator` without opening the main dashboard.
2. **Android Share Intent:** Translucent `ShareHandlerActivity` captures `ACTION_SEND`, dispatches tasks to `QueueOrchestrator`, displays a confirmation Toast, and immediately calls `finish()`.
3. **Dashboard (`HomeScreen`), Preview & Batch Queue:** Users paste single or multiple URLs, pick format/quality in Unified Preview (or start/schedule immediately), monitor active progress, play downloaded media, or move items into the Private Vault.
4. **In-App Browser, Universal Sniffer & Watch Queue (`BrowserActivity`, `SnifferBottomSheet`, `WatchQueueBottomSheet`):** Users browse sites protected by Brave Adblock Rust; streams across all open tabs (`otherTabsMedia` + `cachedSnifferItems` via `SnifferCacheRepository`) are aggregated universally and grouped automatically (*By Series* / *By Page* / *Flat List*) or into custom drag-and-drop groups (`SnifferMediaGrouper`, `SnifferGroupComponents`). `.zip`/`.rar` items expose direct **`▶ Play Archive`** and **`+ Queue`** actions (`StreamUrlResolver.resolveSniffedArchiveItem`). In `WatchQueueBottomSheet`, **By Series** preserves exact playback order (`preserveGroupOrder = true`) so whole folder blocks can be reordered (`▲`/`▼` via `reorderGroupBlocks`) and streamed in `MediaViewerScreen` (with `VideoPlaybackPositionRepository` and instant playlist playback `startOnlineStreamPlaylist`).
5. **Smart Music, Synced Lyrics & Native Radio (`MusicHubScreen`, `ui/screens/music/*`, `TrackLyricsPanel`):** Users search via **YouTube Music (Studio)** (locale-aware `gl`/`hl`, inline artist cards, original creator ranking over re-uploaders, `rankStudioResults`, official audio fallback, & **Refresh Studio**), **YouTube (General)**, or **Artists** (**Artist Profile** with *Top Songs*, *Albums & Singles*, *Similar Artists*, and **Album Detail**), bulk-paste tracks, **YouTube Playlist/Channel URLs**, or **TikTok** share links/text (*"Search full version on YT Music"* & *"Add to Queue"*), or launch Smart Radio via **Native YouTube Music Radio (`RDAMVM`/`RD`)** with **`continuationToken`**, **Radio Mood Tuner** (`Normal`/`Familiar`/`Discover`/`Popular`/`Deep Cuts`), *Related* tab, and Deezer ISRC + MusicBrainz/ListenBrainz fallbacks. Includes **Liked Songs**, saved playlist CRUD & drag-and-drop reordering, `⋮` queue actions & ❤️ toggles, **Dynamic Island Player Container** + 3 player themes, **LRCLIB Synced Lyrics**, **Split Audio Mixer**, **Native EQ/BassBoost (`AudioEffectsController`)**, **Sleep Timer (`SleepTimerBottomSheet`)**, **Snackbar Undo**, *Shuffle*, and *Repeat* (`Off`/`All`/`One`/`Selected` with `1×`–`∞`).
6. **First-Launch Signature Intro (`SignatureIntroOverlay`):** Plays a one-time French-style calligraphy signature (`suzuya4w`) on first launch and defers runtime permission dialogs until completion.

---

## 🧠 4. Downloader & Streaming Engine Architecture

### 4.1. URL Routing & Scrapers (`scraper/`)
* `PlatformDetector` recognizes 14 social platforms (`Instagram`, `Facebook`, `TikTok`, `X`, `YouTube`, `Reddit`, `Pinterest`, `Threads`, `Bluesky`, `SoundCloud`, `Bandcamp`, `Twitch`, `Dailymotion`, `Vimeo`) or falls back to `DirectLink`.
* `ScraperFactory` dispatches to the matching `MediaScraper` implementation, producing `MediaItem` + `MediaFormatOption` lists (including `requiresAudioMux` to distinguish DASH video-only streams from progressive streams).
* `YouTubeScraper` prioritizes on-device `NewPipeExtractor` with customizable Cobalt (URL & API Key) and Invidious fallbacks.

### 4.2. Queue & Download Worker (`orchestrator/` & `worker/`)
* `QueueOrchestrator` uses Room as the single source of truth with a `Mutex` enforcing `maxConcurrentDownloads`, scheduled one-shot `WorkManager` + `AlarmManager` triggers, and carousel fan-out.
* `DownloadWorker` selects the appropriate engine (`HlsDownloadEngine`, `DashDownloadEngine`, or `MultiThreadDownloadEngine`), handles expired CDN URL refresh (`HTTP 403/410`), and inspects local audio tracks via `AudioExtractor.getAudioTrackInfo()` before fetching/muxing separate audio.

### 4.3. ZIP/RAR Archive Streaming, Hybrid Grouping & Watch Queue (`StreamUrlResolver`, `SnifferMediaGrouper`, `WatchQueueBottomSheet`)
* `RemoteZipReader` and `RemoteRarReader` parse remote archive headers via HTTP `Range` requests. `StreamUrlResolver.resolveSniffedArchiveItem()` forwards WebView headers/cookies for `.zip`/`.rar` items and assigns clean `customGroup` labels (`SnifferMediaGrouper.cleanArchiveGroupTitle`).
* `LocalZipStreamServer` serves local streams to Media3 over an isolated loopback client (`localProxyClient` with `Proxy.NO_PROXY` in `DualNetworkDataSourceFactory`). Store-mode (`-m0`) RARs stream directly via pure Kotlin HTTP Range without disk caching, while compressed/solid RARs (`-m1`–`-m5`) use `RarRollingStreamSession` (`RarArchiveBridge` / `libsuzu_rar_jni.so`) or offload to **PC/Laptop Companion Relay** (`RarRelayClient` + `PcRelayRollingSession` ➔ `suzu-rar-relay/`):
  - **Upstream Validation & PC Relay Resilience:** `RarRollingStreamSession.validateRangeHttpResponse()` rejects `Content-Type: text/html` and invalid non-`206` responses when `startPos > 0`. On the PC Relay side, `RarRelayClient` pre-warms at startup (`SuzuApplication`), runs 2-burst UDP auto-discovery (~850 ms) + `lastKnownRelay` TCP fallback, sends 45s heartbeats post-100%, auto-reconnects/resumes up to 10× in `streamSlice()` + recovers from HTTP `404` with `TCP_NODELAY`/`SO_KEEPALIVE`, and monitors upstream PC download speed (`SlowRelaySpeedMonitor` in `PcRelayRollingSession`, flagging `< 150 KB/s` after a 6s warmup so `MediaViewerScreen` offers a 1-tap `LocalZipStreamServer.switchRollingSessionToDevice()` fallback to on-device buffering), while `rar_engine.py` protects active streams via `active_streams` (`IDLE_SESSION_TTL_SEC = 1800` only when idle).
  - **Progressive MKV Cluster Seeking & Crash-Safe Subtitles:** `MkvProgressiveClusterIndex` (Android) and `MkvClusterScanner` (`rar_engine.py`, streamed incrementally via `?fromCluster=N`) structurally scan top-level EBML `Cluster` + `Timecode` elements (skipping `Attachments`/fonts). `ProgressiveMkvExtractor` wraps `MatroskaExtractor(FLAG_DISABLE_SEEK_FOR_CUES)` to replace `SeekMap.Unseekable` with `ProgressiveClusterSeekMap` so seeking works up to the buffered time limit without resetting to `00:00`. `SafeSubtitleParserFactory` wraps `DefaultSubtitleParserFactory` to catch `IllegalStateException` from Media3 1.5.1 `SsaParser` on fansub ASS packets lacking `BlockDuration`.
  - **Cache & Marathon Strategies + 1-Tap Save:** `UserPreferencesRepository` exposes 3 `RarStreamStrategy` modes (`STREAMING`, `MARATHON_PRELOAD`, `PC_FAST_PULL`) alongside `RarBufferingMode` (`AUTO`, `DEVICE_ONLY`, `PC_RELAY`) and `Instant-Start MKV`. `LocalZipStreamServer` synchronizes session creation (`sessionCreateLock`), maintains a 3-episode sliding window (`MAX_MARATHON_ROLLING_SESSIONS = 3`) with `triggerMarathonPreload()`, cancels stale preloads on episode jumps in `setActivePlaybackToken()`, keeps a 3-minute grace period (`DEFAULT_ROLLING_GRACE_PERIOD_MS = 180_000L`), and supports 1-tap `saveRollingEpisodeToStorage()`.

### 4.4. Smart Music, Native YTM Radio, Synced Lyrics, Audio Mixer, Sleep Timer & Video Resume
* **`MusicSearchClient`, `SmartRadioEngine` & `TikTokScraper`:**
  - Combines YouTube Music *Songs* search (`WEB_REMIX`, locale-aware `gl`/`hl`, `NewPipeExtractor` fallback), `YOUTUBE_GENERAL`, and `ARTISTS` (`searchArtists`, `fetchArtistProfile` expanding `VL...` top songs up to 25 tracks, `fetchAlbumDetail`, `searchAlbums`, `selectInlineArtistsForSongQuery`, `MusicArtistLink` / `resolvedArtistLinks()`, and `albumBrowseId`).
  - Parses `playlistPanelVideoWrapperRenderer` cleanly (`collectPrimaryPlaylistPanelRenderers`), runs **Native YouTube Music Radio** (`fetchYouTubeMusicRadioPage` with `continuationToken`, `visitorData`, `relatedBrowseId` `MPTRt_...`, `RadioMood.tunerSettingValue`, optional `SAPISIDHASH` cookie auth) + `fetchYouTubeMusicRelated`, and falls back to **Deezer** (`selectMatchingDeezerSeed`) + **MusicBrainz ISRC ➔ ListenBrainz Labs**.
  - [`MusicRadioRepository`](app/src/main/java/com/suzu/downloader/data/repository/MusicRadioRepository.kt) (`filesDir/suzu_music_radio.json`) persists `radioMood`, `likedSongs`, `blockedArtists`, `likedSeeds`, playlist CRUD & drag-reorder (`moveSavedPlaylist`, `moveTrackInPlaylist`, `moveLikedSong`), and session signals (`recordQuickSkip`, `recordFullPlay`).
* **Synced LRC Lyrics (`LyricsClient`, `LyricsModels`, `TrackLyricsPanel`):** Queries **LRCLIB** with strict candidate scoring, variant/re-uploader title fallbacks, local ID3 tag parsing, multi-version picker, output latency compensation (`PlaybackService.getCurrentOutputLatencyMs()`), accurate LRC `[offset:]` direction, per-track offset persistence (`lyrics_offsets_v1.json`), `±0.2s`/`±1s` calibration buttons, and long-press line snap-sync.
* **Split Audio Mixer, Equalizer, Sleep Timer & Multi-Track Queue (`AudioMixerBottomSheet`, `AudioEffectsController`, `SleepTimerBottomSheet`, `PlaybackService`):** Independent **Music** vs **Stream Video** volume controls, native `Equalizer`/`BassBoost`/`LoudnessEnhancer`, unified Sleep Timer (`SleepTimerState` countdown with `SystemClock.elapsedRealtime()`, gentle volume fade-out, `+5 min`, and *End of current track/episode*), `TeeAudioProcessor` + `SpectrumAnalyzer` (24-band Goertzel, 1024-sample window, 3-zone adaptive normalization, spectral-flux `kickPunch`/`snarePunch`), `WAKE_LOCK` + `C.WAKE_MODE_NETWORK`, `DefaultLoadControl` (`20s–120s`), `DefaultLoadErrorHandlingPolicy(6)`, network-switch mid-track recovery, and stop-on-app-close.
* **Modularized Music Hub & Media Viewer UI:**
  - `MusicHubScreen.kt` delegates Now Playing/Spectrum/Dynamic Island/Spotlight cards to `ui/screens/music/MusicNowPlayingCards.kt`, Artist/Album/Saved Collection/Drag-Reorder sections to `MusicExploreSections.kt`, and track rows to `MusicTrackRows.kt`.
  - `MediaViewerScreen.kt` (Video Player) works alongside `AudioPlayerSlide.kt`, `ImageCarouselSlide.kt`, and `ViewerDialogs.kt`, supporting `BottomSheetNestedScroll` anti-bounce, anime-styled subtitle customization (`SubtitleStylePreset`, `SubtitleSizePreset`), `VideoPlaybackPositionRepository` (`video_resume_positions.json`, 30-day TTL, max 40 entries), and `LocalPlaylistStore`.
* **Lossless Ogg-Opus Remux & YouTube Chunking:** `DownloadWorker` + `AudioExtractor` remux YouTube Opus (WebM) losslessly via `MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG` on Android 10+ (falling back to AAC `.m4a`). `MultiThreadDownloadEngine` uses `YOUTUBE_MIN_CHUNK_SIZE = 256 KB` for fast multi-thread audio downloads.

### 4.5. Cast to PC Companion (`suzu-rar-relay/`, `RarRelayClient`, `LocalLanMediaServer`, `PcCastBottomSheet`)
* **PC Companion Cast Engine (`cast_manager.py` & `relay.py` v3):**
  - Automatically detects **`mpv`** (including Windows portable builds & Registry lookups), **`VLC`**, and falls back to Built-in **Web Player** (`/cast` with HTML5 + `hls.js`), with `--mpv-path`/`--vlc-path` overrides.
  - Exposes `/api/cast/start`, `/api/cast/status`, `/api/cast/command`, `DELETE /api/cast`, and native M3U playlist endpoints (`/api/cast/playlist/<id>.m3u`, `/api/cast/item/<id>/<idx>/<encodedName>`).
  - Controls `mpv` via JSON IPC (`--input-ipc-server`), `VLC` via HTTP remote, and `/cast` via command polling + state push — including **Playback Speed (`speed`)**, **Subtitle Track (`sub_track`)**, and **Audio Track (`audio_track`)** switching (`CastStatus.speed`, `subTracks`, `audioTracks`).
  - `proxy_cast_stream()` forwards headers/cookies, rewrites HLS manifests, supports Direct Byte-Slice (`sliceOffset`/`sliceLength`) for remote ZIP/RAR Store (`-m0`), auto-resumes HTTP `Range` up to 8×, and uses Progressive Cast (`Accept-Ranges: none`) while RAR extraction is in progress.
* **Android Cast Client, LAN Server & Wake Sync (`RarRelayClient`, `LocalLanMediaServer`, `PcCastBottomSheet`, `MediaViewerScreen`):**
  - `LocalLanMediaServer` serves local phone/Vault files over a 24-char token-protected LAN HTTP server (`exposePlaylistForLan`) backed by `PARTIAL_WAKE_LOCK` + `WifiLock`.
  - `launchPlaylistCastToPc()` maps all `slides` to `List<RarRelayClient.CastPlaylistItem>` with **Direct PC-to-Internet** routing for remote URLs/archives and lazy `rarMeta` extraction on episode changes.
  - `MediaViewerScreen` provides `PcCastPickerBottomSheet`, `PcCastRemoteOverlay` (including speed/subtitle/audio track pickers), two-way episode sync, `ON_RESUME` wake-from-sleep recovery (3× Wi-Fi retry + `rememberSaveable`), and progress persistence to `VideoPlaybackPositionRepository`.

---

## 🔒 5. Security, Privacy, Backup & Updates

* **Isolated `:auth` Process:** `LoginActivity` runs in `android:process=":auth"`. `SuzuApplication.onCreate()` calls `WebView.setDataDirectorySuffix("auth")` and skips Room/NewPipe initialization in `:auth`, clearing cookies on exit.
* **Credential Encryption:** `SecureCryptoHelper` encrypts proxy passwords, custom Cobalt API keys, and platform session cookies using Android Keystore AES-GCM.
* **Scoped Storage, Rename & Vault:** Downloads stage in private cache before moving to public `MediaStore` (`IS_PENDING = 1 -> 0`) or SAF folders. Vault files stay in private app storage behind biometric lock. In-app **Rename** (`MediaStoreManager.renamePhysicalMedia`, `VaultManager.renameVaultFile`, `RenameFileDialog`) preserves extensions and source links across `MediaStore` (including Android 10/11+ write-request dialogs), SAF, and `file://`.
* **Two-Way Sync & Full Backup v2 (`HistoryBackupManager`):** `MediaRecoveryScanner`, `PersistentHistoryIndex`, `SafHistoryHelper`, and `HomeViewModel.performHistorySyncPass` maintain two-way sync including external in-place renames and post-reinstall recovery. Full Backup JSON v2 exports and restores download history (with sensitive headers stripped), `suzu_music_radio.json`, `lyrics_offsets_v1.json`, `stream_watch_queue.json`, `browser_bookmarks.json`, `suzu_audio_effects.json`, and `video_resume_positions.json` (`VideoPlaybackPositionRepository.reloadFromDisk`).
* **In-App Updates & About (`UpdateChecker`, `SettingsDialogs`):** `UpdateChecker.parseReleaseResponse` queries GitHub Releases (`Suzuya4w/SuzuDownloader`), handles semver pre-release tags, prioritizes signed release APKs with matching `.apk.sha256`/`checksums.txt` verification, and `MainActivity` auto-resumes APK installation on `ON_RESUME` once *Install unknown apps* is granted. `AboutAppBottomSheet` displays version/ABI metadata, GPLv3 license, privacy guarantees, GitHub links, and open-source attributions.

---

## 🚀 6. Build System & CI/CD

* **Gradle Kotlin DSL & Version Catalog:** `app/build.gradle.kts` and `gradle/libs.versions.toml` with `ndk.abiFilters` locked to 64-bit (`arm64-v8a`, `x86_64`).
* **GitHub Actions:**
  * [`.github/workflows/ci.yml`](.github/workflows/ci.yml): Runs `./gradlew lintDebug`, `./gradlew testDebugUnitTest`, and `./gradlew assembleDebug` on `main`/`master`.
  * [`.github/workflows/release.yml`](.github/workflows/release.yml): Builds signed/unsigned `assembleRelease` APK (using `ANDROID_KEYSTORE_*` secrets when configured), generates `.sha256` & `checksums.txt`, and publishes GitHub Releases on `v*` tags.
