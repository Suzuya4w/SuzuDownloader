# 📱 Suzu Downloader

<p align="center">
  <strong>The Invisible Android Downloader</strong><br />
  Privacy-first, ad-free, open-source media downloader, universal media player, smart music hub, and PC Cast companion for Android.
</p>

<p align="center">
  <a href="https://github.com/Suzuya4w/SuzuDownloader/releases/latest">
    <img src="https://img.shields.io/github/v/release/Suzuya4w/SuzuDownloader?style=for-the-badge&logo=github&color=2EA043" alt="Latest Release" />
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(64--bit)-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android 8.0+ 64-bit" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin & Jetpack Compose" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-GPLv3-blue?style=for-the-badge" alt="License GPLv3" />
  </a>
</p>

<p align="center">
  <a href="#-quick-start-for-users"><strong>⬇️ Download & Quick Start</strong></a> ·
  <a href="#-screenshots">Screenshots</a> ·
  <a href="#-highlights">Features</a> ·
  <a href="#-pc-companion-relay--cast-suzu-rar-relay">PC Companion</a> ·
  <a href="#-build-from-source-developers">Build from Source</a>
</p>

---

## 📸 Screenshots

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/01_home.png" width="220" alt="Home Dashboard" /><br />
      <sub><b>Home & Download Queue</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/02_music_hub.png" width="220" alt="Smart Music Hub & Radio" /><br />
      <sub><b>Smart Music Hub & Spectrum</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/03_browser_sniffer.png" width="220" alt="Browser & Universal Media Sniffer" /><br />
      <sub><b>Browser, Adblock & Sniffer</b></sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/04_video_player.png" width="220" alt="In-App Video Player" /><br />
      <sub><b>Video Player, Subs & PC Cast</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/05_quick_convert.png" width="220" alt="Quick Media Convert" /><br />
      <sub><b>Quick Media Convert</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/06_settings_vault.png" width="220" alt="Settings & Private Vault" /><br />
      <sub><b>Settings & Private Vault</b></sub>
    </td>
  </tr>
</table>

---

## 🚀 Quick Start (For Users)

1. **Download the latest APK** from [**GitHub Releases**](https://github.com/Suzuya4w/SuzuDownloader/releases/latest) *(requires Android 8.0+ on a 64-bit `arm64-v8a` or `x86_64` device)*.
2. **Install the APK:** Tap the downloaded `.apk` and allow **Install unknown apps** when prompted.
3. **Start downloading effortlessly:**
   - **From any app:** Tap **Share ➔ Suzu Downloader** for invisible background downloads.
   - **From Quick Settings / Notification:** Use the **Quick Download** or **Identify Song** tiles without opening the app.
   - **Inside Suzu:** Paste one or more URLs on **Home**, browse with the built-in **Adblock Browser & Sniffer**, or explore tracks in **Music Hub**.
4. **Stay updated automatically:** Open **Settings ➔ Check for Updates** — the built-in updater downloads new GitHub Releases and verifies their **SHA-256** checksum automatically.

<details>
<summary><b>🔐 Verify Download Integrity (SHA-256 Checksum Guide)</b></summary>

Every release on [GitHub Releases](https://github.com/Suzuya4w/SuzuDownloader/releases) automatically publishes `checksums.txt` and per-file `.sha256` assets alongside the signed APK and `suzu-rar-relay.zip`.

**Windows (PowerShell):**
```powershell
Get-FileHash .\app-release.apk -Algorithm SHA256
# Compare the Hash output against the matching line in checksums.txt
```

**Linux / macOS:**
```bash
sha256sum -c checksums.txt --ignore-missing
```

</details>

---

## ✨ Highlights

- **Invisible Background Workflows:** Share Sheet (`ACTION_SEND`), Direct Reply notification, Home Screen Widgets, and Quick Settings Tiles (*Quick Download* & *Identify Song*).
- **Multi-Engine & 14+ Platforms:** Parallel HTTP Range with resume checkpoints, native HLS (`.m3u8`, `AES-128`, fMP4) & DASH (`.mpd`), Dual-Network acceleration, and scrapers for YouTube (`NewPipeExtractor` + Cobalt/Invidious), TikTok (including Live/Motion Photos), Instagram, X, Facebook, Reddit, Pinterest, Threads, Bluesky, SoundCloud, Bandcamp, Twitch, Dailymotion, Vimeo, and direct/file-hoster links.
- **In-App Browser, Rust Adblock & Universal Sniffer:** Multi-tab browser with selectable search engine (`DuckDuckGo`, `Brave`, `Startpage`, `Bing`, `Google`), native Rust Brave Adblock (`suzu-adblock-jni`), cross-tab stream sniffer with series grouping, and bookmark auto-backup (JSON & HTML).
- **Universal Media Player & Cast to PC:** Jetpack Media3 + NextLib FFmpeg player with anime-style subtitles, **SponsorBlock (k-Anonymity)** & MKV/MP4 chapters, Resume Watching, Split Audio Mixer, lazy-attach native EQ, Sleep Timer, remote/local **ZIP & RAR archive streaming**, and **Cast to PC** (`mpv` / `VLC` / Web Player).
- **Smart Music Hub & Synced Lyrics:** Dynamic Island player, 3 Now Playing themes (*Spotlight*, spinning *CD Jewel Case*, *Compact*), real-time 24-band Goertzel DSP spectrum, LRCLIB synced lyrics, Native YouTube Music Radio + Mood Tuner, local pinned folders, offline playlist sync, and auto-backup / auto-restore on reinstall (JSON / `.m3u8` / `.txt` + Android 11+ All Files Access).
- **Zero-Bloat Quick Media Convert:** Photo & Multi-Photo Slideshow (up to 25 photos) + Music ➔ `.mp4` (with YouTube/TikTok audio search & pre-download preview), Video ➔ Android Motion Photo (`*_MP.jpg`) with Auto Sharpest / custom frame / HD Gallery cover photo, cover sharpening, & Live Photo ending transitions (`Crisp` / `Camera Shutter` / `Zoom Snap` / `Soft Focus`), Video ➔ Animated GIF89a, Audio Trimmer, Video ➔ Audio, and JPG/PNG/WebP conversion.
- **Privacy & Security First:** Biometric **Private Vault**, isolated `:auth` login process, DNS-over-HTTPS (DoH), HTTP/SOCKS5 proxy (Tor/Orbot), and Android Keystore AES-GCM cookie encryption.
- **Bilingual & Complete Backup:** Full English & Indonesian localization parity (`AppStrings`), two-way Scoped Storage/SAF sync, in-app file rename, and Full Backup JSON v2.

<details>
<summary><b>📖 Explore the Full Technical Feature Breakdown</b></summary>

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
- ▶️ **In-App Media Player, Watch Queue, Video Resume, SponsorBlock & Chapters, Sleep Timer, Lyrics & Smart Music Radio:**
  - Integrated video/audio/photo player powered by **Jetpack Media3 (ExoPlayer)** + **NextLib FFmpeg** (`MediaViewerScreen`, `VideoPlayerOverlays`, `AudioPlayerSlide`, `ImageCarouselSlide`, `PlaybackService`) with background playback, **SponsorBlock (k-Anonymity) & MKV/MP4 Chapter Markers** (`SponsorBlockClient`, `VideoChapterSponsorOverlays`), **Open Local Media (`LocalMediaScanner`, multi-select files & entire folders + OS `ACTION_VIEW` for `video/*`, `audio/*`, and `image/*`)**, **Local Photo Gallery with 4s Slideshow Mode, Animated GIF/WebP Support (`coil-gif`), Built-In Motion Photo Preview (tap Motion / long-press to play embedded MP4, plus persistent Continuous Loop mode), & 1-Tap Copy to Private Vault**, **Split Audio Mixer**, **Native Equalizer / BassBoost / LoudnessEnhancer** (`AudioEffectsController`), **Identify Song (`MusicSearchHelper`)** via Google Sound Search Intent with Shazam fallback (no `RECORD_AUDIO` permission or API key), **Unified Sleep Timer** (`SleepTimerBottomSheet`), **Dynamic Island Mini-Player**, cover art recovery, **anime-style subtitles** (`Outline`/`Drop Shadow`/`Semi-Transparent`/`Black Box` & `Small`–`XL`), **Resume Watching** (`ASK_PILL`/`AUTO_RESUME`/`OFF`), and network-switch recovery.
  - **Grouped Watch Queue & Whole-Folder Reordering:** Persistent **By Series** (default) vs **Flat List** modes preserving exact playback order, `▲`/`▼` folder block reordering, drag-to-group, and per-group actions.
  - **Smart Music, Synced Lyrics, Local Music Folders & Native Radio (`MusicHubScreen`):** Dynamic Island Player Container (3 GPU-morphed states), 3 Now Playing themes (*Spotlight*, *CD Jewel Case*, *Compact*), **Synced LRC Lyrics via LRCLIB** (`TrackLyricsPanel` with latency compensation, multi-version picker, persistent per-track offset, & long-press line snap-sync), **Real-Time 24-Band Audio Spectrum (`SpectrumAnalyzer`, 1024-sample Goertzel DSP)**, pinned local music folders with background ID3 enrichment, **YouTube Music (Studio)**, **YouTube (General)**, **Artists** (*Artist Profile* & *Album Detail*), **Bulk Paste** (YouTube Playlists/Channels & TikTok audio links), **Native YTM Radio (`RDAMVM`/`RD`) + Radio Mood Tuner** with Deezer/MusicBrainz/ListenBrainz fallback, **Liked Songs**, saved playlist CRUD + drag-reorder, **1-Click Batch Offline Download** with automatic `localUri` sync, **Standalone Playlist Backup/Export/Import & Auto-Restore on Reinstall** (JSON / `.m3u8` / `.txt` + debounced auto-backup snapshot with optional `MANAGE_EXTERNAL_STORAGE` All Files Access on Android 11+), **Stats for Nerds**, and **Blocked Artists**.
  - **Remote & Local ZIP/RAR Streaming, PC Companion Relay & Progressive MKV Seeking:** Stream remote `.zip`/`.rar` videos without full downloads (HTTP Range for Store `-m0` + native `suzu-rar-jni` via `libarchive` or **PC Companion Relay** `suzu-rar-relay/` with UDP auto-discovery, slow-PC detection with 1-tap *Use Phone* switch, **Instant-Start MKV + Progressive Cluster Seeking**, 3 cache/marathon strategies, crash-safe ASS subtitles, and 1-tap *Save Episode to Storage*).
  - **Cast to PC (`mpv` / `VLC` / Built-in Web Player):** Cast local videos (including Vault/SAF), online streams, or ZIP/RAR episode playlists to `suzu-rar-relay/` v3 with native PC Prev/Next & Auto-Next, phone remote control (Play/Pause, Seek, Volume/Mute, Speed, Subtitle & Audio Tracks, Fullscreen, Resume on Phone), and two-way sync on wake.
- 🔒 **Privacy & Security:**
  - **Private Vault:** Hidden private media storage outside public galleries, protected with biometric authentication (`androidx.biometric`).
  - **Isolated Login Process (`:auth`):** WebView login cookies run in a separate OS process (`android:process=":auth"`) to isolate cookies and Chromium memory from the main process.
  - **Networking & Encryption:** **DNS-over-HTTPS (DoH)** (Cloudflare, Google, Quad9, Custom), **HTTP / SOCKS5 Proxy (Tor/Orbot)**, and credential/cookie encryption via Android Keystore AES-GCM (`SecureCryptoHelper`).
- 📂 **Two-Way Scoped Storage Sync, Quick Media Convert, File Rename, Full Backup v2 & Scheduling:**
  - Automatic media categorization (`Movies/Pictures/Music/Download/SuzuDownloader`) or custom SAF folder, auto-prune/auto-restore, **Quick Media Convert (`QuickMediaConverter` + `PhotoMusicVideoEncoder` + `AnimatedGifEncoder`)** with live looping preview and unified precision timestamp/duration jump controls (`mm:ss` & `±1s`/`±5s`/`±0.1s`), **In-App File Rename** with external sync, **Full Backup JSON v2** (`HistoryBackupManager`), and scheduled downloads via `WorkManager` + `AlarmManager`.
- 🔄 **In-App Update Checker & Localization:**
  - GitHub Releases updater with SHA-256 verification, pre-release semver comparison, signed APK priority, and complete English (`values`) / Indonesian (`values-in` & `values-id`) parity.

</details>

---

## 💻 PC Companion Relay & Cast (`suzu-rar-relay`)

For fast LAN RAR5/RAR4 streaming and **Cast to PC** (`mpv` / `VLC` / built-in Web Player):

1. Download `suzu-rar-relay.zip` from [**GitHub Releases**](https://github.com/Suzuya4w/SuzuDownloader/releases/latest) (or use the `suzu-rar-relay/` folder directly).
2. Ensure **Python 3** is installed *(zero `pip` dependencies required)*.
3. Run `start-relay.bat` (manual mode) or right-click `install-autostart.bat` ➔ **Run as administrator** (background auto-start + local Wi-Fi firewall rule).

See [suzu-rar-relay/README.md](suzu-rar-relay/README.md) for full PC Companion documentation.

---

## 🛠️ Build from Source (Developers)

### Tech Stack
- **Languages:** Kotlin (Android Native), Rust (`suzu-adblock-jni`), C (`suzu-rar-jni`), Python 3 stdlib (`suzu-rar-relay`)
- **Architecture & UI:** Jetpack Compose (Material 3), MVVM + UDF, Manual DI (`AppContainer`), Room v6, DataStore, WorkManager
- **Media & Networking:** Jetpack Media3 + NextLib FFmpeg, Coil 2 (`coil-video`, `coil-gif`), OkHttp 4 (DoH/Proxy), Jsoup, `NewPipeExtractor`

### Prerequisites
- **Android Studio** Ladybug / Koala or newer
- **JDK 21** & **Android SDK 37** (`minSdk = 26`, target ABIs `arm64-v8a` & `x86_64`)

### Build Commands
```bash
git clone https://github.com/Suzuya4w/SuzuDownloader.git
cd SuzuDownloader

# Run unit tests & lint
./gradlew testDebugUnitTest lintDebug

# Build Debug APK -> app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleDebug

# Build Release APK -> app/build/outputs/apk/release/app-release.apk
./gradlew assembleRelease
```

<details>
<summary><b>⚙️ Rebuilding Native JNI Modules (Optional)</b></summary>

Pre-built `libsuzu_adblock_jni.so` and `libsuzu_rar_jni.so` binaries for `arm64-v8a` and `x86_64` are already committed under `app/src/main/jniLibs/`, so normal Gradle builds do not require Rust or the Android NDK.

1. **`suzu-adblock-jni` (Rust):** requires Rust Android targets (`aarch64-linux-android`, `x86_64-linux-android`), `cargo-ndk`, and Android NDK:
   ```bash
   cd suzu-adblock-jni
   cargo ndk -t arm64-v8a -t x86_64 -o ../app/src/main/jniLibs build --release
   ```
2. **`suzu-rar-jni` (C / `libarchive`):** requires Android NDK (`ANDROID_NDK_HOME` or `ANDROID_HOME\ndk`) and `libarchive-3.8.11` sources in `suzu-rar-jni/third_party/libarchive-3.8.11`:
   ```powershell
   .\suzu-rar-jni\build-android.ps1
   ```

</details>

---

## ⚠️ Disclaimer

Suzu Downloader is intended strictly for personal, non-commercial use (such as backing up your own media, archiving open/public content, or playing local files). Users are solely responsible for complying with copyright laws and the Terms of Service of any third-party platforms they interact with.

---

## 🛡️ License & Privacy

Licensed under the **GNU General Public License v3.0 (GPLv3)** — see [LICENSE](LICENSE) for details. Ad-free, zero third-party analytics/tracking, and 100% open-source.
