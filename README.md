# 📱 Suzu Downloader

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%20(64--bit)-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android 64-bit" />
  <img src="https://img.shields.io/badge/Language-Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Compose" />
  <img src="https://img.shields.io/badge/Min%20SDK-26%20(Android%208.0)-brightgreen?style=for-the-badge" alt="Min SDK" />
  <img src="https://img.shields.io/badge/License-GPLv3-blue?style=for-the-badge" alt="License GPLv3" />
</p>

> **The Invisible Android Downloader** — A privacy-first, ad-free, multi-purpose Android media downloader & player featuring direct archive streaming, a smart music hub, PC Companion casting, and background-first workflows.

---

## 🌟 Key Features

- 🚀 **The Invisible App & First-Launch UX:**
  - **Quick Direct Reply Notification & Quick Settings Tiles:** Paste URLs to download (`QuickDownloadTileService`) or trigger **Identify Song / Sound Search** (`MusicSearchTileService`) from any app directly via the notification shade or Quick Settings without bringing the full app to the foreground.
  - **Android Share Sheet:** Share URLs from any app straight to **Suzu Downloader** for seamless background processing (`ShareHandlerActivity`).
  - **Signature Intro Overlay (`SignatureIntroOverlay`):** One-time animated calligraphy signature (`suzuya4w`) with shimmer & starlight glint, deferring runtime permission prompts until the intro finishes.
- ⚡ **Multi-Engine Downloader:**
  - **Universal Multi-Threaded HTTP Range Engine:** Parallel segment acceleration with persistent resume checkpoints (`.suzu_meta`), per-CDN rate-limit awareness, small-chunk parallelization (`256 KB`) for YouTube (`googlevideo.com`) anti-throttling, and a configurable **Speed Limiter**.
  - **Native HLS (`.m3u8`) & DASH (`.mpd`) Engines:** Supports fMP4 (`init.mp4`), `AES-128` segment decryption, and separate audio muxing via native Android `MediaExtractor` & `MediaMuxer` (`AudioExtractor`, including lossless WebM-Opus ➔ Ogg-Opus `.opus`/`.ogg` remux on Android 10+ with AAC `.m4a` fallback).
  - **Dual-Network Acceleration (Experimental):** Parallel segment downloading across Wi-Fi and cellular connections.
- 🎬 **Multi-Platform Scrapers (14+ Platforms):**
  - **YouTube:** On-device extraction via `NewPipeExtractor`, progressive vs DASH stream selection, and customizable **Cobalt** & **Invidious** fallback instances (including custom URL & API key in Settings).
  - **Social & Media:** Instagram, TikTok (no-watermark video, photo slideshows, **Android Motion Photo `*_MP.jpg`** via hybrid Google Motion Photo v1/v2 `MotionPhotoMuxer`, **Live Clip `.mp4`**, & **Live Clip + Music `.mp4`** with configurable default format in Settings), X (Twitter), Facebook, Reddit (DASH video + galleries), Pinterest, Threads, Bluesky, SoundCloud, Bandcamp, Twitch, Dailymotion, Vimeo, plus Direct Links & File Hosters (such as Google Drive).
- 🌐 **In-App Browser, Universal Media Sniffer & Brave Adblock Engine:**
  - Multi-tab mini browser with selectable **Search Engine** (`DuckDuckGo`, `Brave Search`, `Startpage`, `Bing`, `Google`), a universal cross-tab media detector (*Universal Cross-Tab Sniffer* with synchronized delete/update), and **Browser Bookmarks Auto-Backup, 1-Tap Restore & JSON/HTML Export-Import** (`BrowserBookmarkBackupManager`, compatible with Chrome/Brave/Firefox Netscape Bookmark HTML).
  - **Hybrid Grouping & Instant Stream Playlist:** Automatic grouping (*By Series*, *By Page*, *Flat List*) and custom drag-and-drop groups, rename/merge/reset, and instant group playlist playback without polluting the Watch Queue.
  - High-performance Rust-based ad & cosmetic script blocking (`adblock` crate via `suzu-adblock-jni`) with parallel filter downloads and automatic background updates (EasyList, uBlock Filters, ABPindo).
- ▶️ **In-App Media Player, Watch Queue, Video Resume, Sleep Timer, Lyrics & Smart Music Radio:**
  - Integrated video/audio/photo player powered by **Jetpack Media3 (ExoPlayer)** + **NextLib FFmpeg** (`MediaViewerScreen`, `VideoPlayerOverlays`, `AudioPlayerSlide`, `ImageCarouselSlide`, `PlaybackService`) with background playback, **Open Local Media (`LocalMediaScanner`, multi-select files & entire folders + OS `ACTION_VIEW` for `video/*`, `audio/*`, and `image/*`)**, **Local Photo Gallery with 4s Slideshow Mode, Animated GIF/WebP Support (`coil-gif`), Built-In Motion Photo Preview (tap Motion / long-press to play embedded MP4), & 1-Tap Copy to Private Vault**, **Split Audio Mixer** (independent Music vs Stream volume), **Native Equalizer / BassBoost / LoudnessEnhancer** (`AudioEffectsController`), **Identify Song (`MusicSearchHelper`)** via Google Sound Search Intent with Shazam fallback, active headset/Bluetooth output detection, `AudioMixMode`-safe Audio Focus bypass, and automatic pause on microphone release (`AudioRecordingCallback` + fallback timeout, no `RECORD_AUDIO` permission or API key), **Unified Sleep Timer** (`SleepTimerBottomSheet` with countdown fade-out & *"End of track/episode"* mode across Music, Video, and PC Cast), **Dynamic Island Mini-Player** (toggleable to a static bar in Settings), cover art recovery (`MediaMetadataRetriever`), **anime-style subtitles** (transparent background + black outline by default, with live `Outline`/`Drop Shadow`/`Semi-Transparent`/`Black Box` style & `Small`–`XL` size pickers), race-condition-safe double-tap seek gestures, playback speed control, touch-isolated full-screen overlays, **Resume Watching** (`ASK_PILL`, `AUTO_RESUME`, or `OFF` via `VideoPlaybackPositionRepository` with 30-day TTL & 40-entry cap), and automatic network-switch recovery + stop-on-app-close.
  - **Grouped Watch Queue & Whole-Folder Reordering:** Persistent **By Series** (default) vs **Flat List** modes preserving exact playback order (`Konosuba ➔ Sakurasou Ep 18 ➔ Nisekoi`), **`▲`/`▼`** buttons to move entire folder blocks, smart initial collapse, drag-to-group, and per-group actions (*Play*, *Rename*, *Merge*, *Download*, *Delete*).
  - **Smart Music, Synced Lyrics, Local Music Folders & Native Radio (`MusicHubScreen`):** Unified music hub featuring the **Dynamic Island Player Container** (3 states: `IDLE_PILL`, `ACTIVE_PILL`, `EXPANDED` with GPU morphing & collapse button), **3 Now Playing themes** (*Spotlight*, spinning *CD Jewel Case* with star spindle hub & persistent pause angle, and *Compact*), **Spotlight Focus modal** (with smooth enter/exit transitions), **Synced LRC Lyrics via LRCLIB** (`TrackLyricsPanel` with output latency compensation, multi-version picker, persistent per-track offset `±0.2s`/`±1s`, long-press line snap-sync, local ID3 tag extraction, & re-uploader/variant title fallback), marquee titles, custom **SleekMusicSeekBar**, and a **Real-Time 24-Band Audio Spectrum (`SpectrumAnalyzer`, 1024-sample Goertzel DSP)** with 3-zone adaptive peak normalization (*Low/Mid/High*) + spectral-flux kick/snare punch without microphone permission. Supports **Local Music Multi-File Picker & Pinned Local Folders** (`LocalMediaScanner` + persistent SAF trees in `MusicRadioRepository` with instant filename-parsed playback, non-blocking background ID3 enrichment, **Smart Radio seeded from local tracks/folders**, and 1-tap **Save Folder as Playlist**), **YouTube Music (Studio)** search (with inline artist cards & **Refresh Studio**), **YouTube (General)**, and **Artists** with **Artist Profile** (*Top Songs*, *Albums & Singles*, *Similar Artists*), **Album Detail**, multi-artist collaboration links, flexible **Bulk Paste** (including YouTube Playlist/Channel URLs and **TikTok** share links/text with **"Search full version on YT Music"** + *"Add to Queue"*), **Native YouTube Music Radio (`RDAMVM`/`RD`) using `continuationToken` & Radio Mood Tuner** (`Normal`, `Familiar`, `Discover`, `Popular`, `Deep Cuts`) with `visitorData`, optional YouTube cookie auth (`SAPISIDHASH`), *Related* tab, record-label-aware deduplication, implicit session signals (*quick-skip*/*full-play*), and **Deezer (strict ISRC) + MusicBrainz + ListenBrainz Labs** fallback. Includes **Liked Songs**, full **Saved Playlist CRUD & Drag-and-Drop Reordering**, **1-Click Batch Offline Playlist Download** with automatic `localUri` sync & live offline counters (`X/Y offline` / `All offline`), **Standalone Music Playlist Backup, Export & Import** (`MusicPlaylistBackupManager`: JSON with Merge/Replace & Smart `localUri` Re-link, Extended **`.m3u8`** export/import, **Share / Copy Tracklist** text, plain **`.txt`** tracklist resolution into a saved playlist, and debounced **Auto-Backup Snapshot** to `Download/SuzuDownloader` + custom SAF folder with 1-tap restore), **Up Next** queue controls (*Play Next*, `⋮` menu & ❤️ per row, *Shuffle*, *Repeat Off/All/One/Selected* `1×`/`2×`/`3×`/`∞`, drag-and-drop with edge auto-scroll, active track auto-focus, & **Snackbar Undo**), **Share**, live **Stats for Nerds (`Audio Info`)**, offline auto-matching, and **Blocked Artists**.
  - **Remote & Local ZIP/RAR Streaming, PC Companion Relay & Progressive MKV Seeking:** Stream videos inside remote `.zip` and `.rar` archives without downloading the full archive (pure Kotlin HTTP Range for Store `-m0` + native `suzu-rar-jni` via `libarchive` or **PC/Laptop Companion Relay** `suzu-rar-relay/` with 2-burst UDP auto-discovery, 4 Keep-Alive workers, `active_streams` timeout protection, 45s heartbeat, LAN auto-reconnect, & **slow-PC internet detection** with a 1-tap **Use Phone** buffering switch). Features **Instant-Start MKV + Progressive Cluster Seeking** (`MkvProgressiveClusterIndex` + `ProgressiveMkvExtractor`) so users can seek forward/backward up to the currently buffered RAR duration without resetting to `00:00`, **3 RAR Cache & Marathon Strategies** (*On-the-Fly*, *Smart Marathon* 3-episode sliding window with dynamic jump priority, and *PC Fast-Pull to Phone Cache*), 1-tap **Save Episode to Storage** without re-downloading, crash-safe **SafeSubtitleParserFactory** for fansub ASS subtitles with missing durations, a **3-minute RAR cache grace period**, and direct **`▶ Play Archive`** & **`+ Queue`** buttons on Media Sniffer cards.
  - **Cast to PC (`mpv` / `VLC` / Built-in Web Player):** Cast local videos (including Vault/SAF via token-protected `LocalLanMediaServer` with WakeLock/WifiLock), online streams (MP4/MKV/HLS with headers/cookies), or entire ZIP/RAR episode playlists to the PC Companion (`suzu-rar-relay/` v3). Supports automatic player detection (`mpv` including Windows portable builds, `VLC`, & `/cast` Web Player fallback via `hls.js`), **native Prev/Next & Auto-Next directly in the PC player**, *Direct PC-to-Internet* + *lazy RAR extraction on-demand* (immune to phone sleep), full phone remote control (Play/Pause, Seek, Volume/Mute, **Playback Speed**, **Subtitle & Audio Track Switching**, Fullscreen, Episode Switch, Resume on Phone), and **automatic two-way sync on wake (`ON_RESUME`)** with watch history progress saving.
- 🔒 **Privacy & Security:**
  - **Private Vault:** Hidden private media storage outside public galleries, protected with biometric authentication (`androidx.biometric`).
  - **Isolated Login Process (`:auth`):** WebView login cookies run in a separate OS process (`android:process=":auth"`) to isolate cookies and Chromium memory from the main process.
  - **Networking & Encryption:** **DNS-over-HTTPS (DoH)** (Cloudflare, Google, Quad9, Custom), **HTTP / SOCKS5 Proxy (Tor/Orbot)**, and credential/cookie encryption via Android Keystore AES-GCM (`SecureCryptoHelper`).
- 📂 **Two-Way Scoped Storage Sync, Quick Media Convert, File Rename, Full Backup v2 & Scheduling:**
  - Automatic media categorization (`Movies/SuzuDownloader`, `Pictures/SuzuDownloader`, `Music/SuzuDownloader`, `Download/SuzuDownloader`) or custom SAF folder, auto-prune/auto-restore, **Quick Media Convert (`QuickMediaConverter` + `PhotoMusicVideoEncoder` + `AnimatedGifEncoder` + `QuickConvertBottomSheet`)** with live looping clip/photo/audio preview, unified precision timestamp/duration jump controls (`mm:ss` / seconds & `±1s`/`±5s` / `±0.1s` across all sliders), and zero external library bloat (**Photo / Multi-Photo Slideshow (up to 25 photos, Crossfade/Cut & Auto/9:16/1:1/16:9 canvas) + Music ➔ Video `.mp4`** with built-in **YouTube Music / YouTube General / TikTok Sound (direct link & viral search)** + **1-tap pre-download stream preview (`▶`/`⏸`)** & Download & Use, **Smart Radio Liked Songs, Saved Playlists, & Linked Local Music Folders** picker, auto offline reuse, local/saved audio, custom duration slider, & exact timestamp jump `mm:ss` / `±1s`/`±5s`, **Audio Trimmer ➔ `.m4a`** with exact timestamp jump, **Video ➔ Android Motion Photo `*_MP.jpg`** with lossless trim, `3s`–`30s`/`Full` presets + `2–60s` custom duration slider, selectable **Custom Cover Frame (Key Photo)** slider with live thumbnail preview, & smooth `TextureView` crossfade preview, **Video ➔ Animated GIF89a** with Floyd-Steinberg dithering & `2–10s` custom duration slider, **Video ➔ Audio `.m4a`/`.ogg`**, **Motion Photo ➔ `.mp4` or Still `.jpg`**, and **Photo Format Convert `JPG`/`PNG`/`WebP`** directly from History `⋮` & Photo Viewer), **In-App File Rename** (from `⋮` menu, Spotlight, Private Vault, & File Info) with automatic external rename sync and source link preservation, unified *Open Link* behavior (local media ➔ external/native app; online streams ➔ in-app browser), **Full Backup JSON v2** (`HistoryBackupManager`: history, playlists/music taste, lyrics offsets, Watch Queue, browser bookmarks, EQ config, & video resume positions), and scheduled downloads via `WorkManager` + `AlarmManager`.
- 🔄 **In-App Update Checker & About Sheet:**
  - Checks latest releases from GitHub Releases (`Suzuya4w/SuzuDownloader`) with SHA-256 checksum verification, pre-release semver comparison, signed-release APK selection priority, automatic install continuation after granting *Install unknown apps*, plus an **About Suzu Downloader** sheet (`AboutAppBottomSheet`) in Settings.
- 🌐 **Localization:** Complete English (`values`) and Indonesian (`values-in` & `values-id`) parity across UI, ViewModels, scrapers, download engines, and archive streaming via `AppStrings`.

---

## 🛠️ Tech Stack & Architecture

- **Languages:** Kotlin (Android Native) + Rust (`suzu-adblock-jni`) + C (`suzu-rar-jni`) + Python 3 stdlib (`suzu-rar-relay`)
- **UI Framework:** Jetpack Compose (Material 3)
- **Architecture:** MVVM + UDF + Manual DI (`AppContainer`)
- **Target ABIs:** 64-bit (`arm64-v8a`, `x86_64`) via `ndk.abiFilters`
- **Background & Queue:** `WorkManager` (`QueueOrchestrator`, `DownloadWorker`) & `AlarmManager`
- **Database & Preferences:** `Room` (v6 with schema migrations) & `DataStore Preferences`
- **Networking & Parsing:** `OkHttp 4` (DoH, Proxy, User-Agent/Retry interceptors), `Jsoup`, `NewPipeExtractor`
- **Media & Images:** `Jetpack Media3`, `NextLib Media3Ext (FFmpeg)`, `Coil 2`

---

## 📦 Prerequisites & Build Instructions

### Android App Prerequisites:
- **Android Studio:** Ladybug / Koala or newer
- **JDK:** OpenJDK 21
- **Android SDK:** Compile SDK 37, Min SDK 26 (Android 8.0 Oreo+), 64-bit device/emulator (`arm64-v8a` or `x86_64`)

### Build Steps:

1. **Clone the repository:**
   ```bash
   git clone https://github.com/Suzuya4w/SuzuDownloader.git
   cd SuzuDownloader
   ```

2. **Run Unit Tests:**
   ```bash
   ./gradlew testDebugUnitTest
   ```

3. **Build Debug APK:**
   ```bash
   ./gradlew assembleDebug
   ```
   *Output APK:* `app/build/outputs/apk/debug/app-debug.apk`

4. **Build Release APK:**
   ```bash
   ./gradlew assembleRelease
   ```
   *Output APK:* `app/build/outputs/apk/release/app-release.apk`

---

## ⚙️ Building Native JNI Modules (Optional)

Pre-built `libsuzu_adblock_jni.so` and `libsuzu_rar_jni.so` binaries for `arm64-v8a` and `x86_64` are already committed under `app/src/main/jniLibs/`, so regular Gradle builds do not require Rust or the Android NDK.

If you modify the native code and need to rebuild the `.so` binaries:

1. **`suzu-adblock-jni` (Rust):**
   - Requires Rust targets (`aarch64-linux-android`, `x86_64-linux-android`), `cargo-ndk`, and Android NDK.
   ```bash
   cd suzu-adblock-jni
   cargo ndk -t arm64-v8a -t x86_64 -o ../app/src/main/jniLibs build --release
   ```

2. **`suzu-rar-jni` (C / `libarchive`):**
   - Requires Android NDK and `libarchive-3.8.11` sources in `suzu-rar-jni/third_party/libarchive-3.8.11` (see NDK path configuration in `suzu-rar-jni/build-android.ps1`).
   ```powershell
   .\suzu-rar-jni\build-android.ps1
   ```

---

## 🛡️ License & Privacy

This project is licensed under the **GNU General Public License v3.0 (GPLv3)**. See [LICENSE](LICENSE) for full details. Ad-free, zero third-party analytics/tracking, and 100% open-source.
