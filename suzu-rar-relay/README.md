# SuzuDownloader PC/Laptop RAR Relay & Cast Companion (`suzu-rar-relay`)

Ultra-lightweight companion server (Python 3 standard library only, zero `pip install` dependencies) for fast RAR5/RAR4 streaming/decompression and **PC video casting** from **SuzuDownloader Android** on the same local Wi-Fi network.

## Key Features (v3)

### 1. RAR Companion Relay (`rar_engine.py`)
- **True On-the-Fly Streaming:** Decompresses directly via native `libarchive` (`archiveint.dll` on Windows 11 / `libarchive.so` on Linux) from the first 512 KB using 4 parallel *HTTP Keep-Alive* workers and *Virtual Mini-RAR Slicing* (fetching only the target episode's byte range for non-solid archives). Automatically falls back to `UnRAR.exe` / `7z.exe` / `bsdtar` if `libarchive` is unavailable.
- **UDP Auto-Discovery (Port `48765`):** Your phone automatically finds the PC when opening RAR streams or the Cast picker (plus startup pre-warming) without typing IP addresses manually.
- **Progressive MKV Cluster Indexing (`MkvClusterScanner`):** Incrementally scans EBML `Cluster` + `Timecode` headers (skipping `Attachments`/fonts) and sends them to the phone via `/api/progress/<sid>?fromCluster=N` so you can seek forward/backward within the buffered range before 100% completion.
- **Drop-Proof Active Session Protection:** `active_streams` tracking ensures the idle auto-cleanup loop (30-minute idle TTL) never evicts an actively streaming session, backed by `TCP_NODELAY`, `SO_KEEPALIVE`, **Smart Marathon**, and **PC Fast-Pull to Phone Cache** support.

### 2. Cast to PC (`cast_manager.py` — `mpv` / `VLC` / Built-in Web Player)
- **Automatic PC Player Detection:** Automatically locates **`mpv`** (including Windows portable builds in `Downloads`/`Desktop`/`scoop`/Registry), **`VLC`**, and falls back to the built-in **PC Browser Web Player** (`/cast` using HTML5 + `hls.js`) without manual configuration. Custom paths can be set via `--mpv-path` or `--vlc-path`.
- **Native Playlist, Prev/Next & Auto-Next on PC:** Sends the entire episode list as a native playlist (`/api/cast/playlist/<id>.m3u` & `/api/cast/item/<id>/<idx>/<name>`), enabling **`|<` / `>|`** buttons and **Auto-Next** directly inside `mpv`, `VLC`, and the Web Player — complete with two-way episode sync and automatic wake-from-sleep state recovery on Android.
- **Remote Speed, Subtitle & Audio Track Controls:** Change PC playback speed (`0.5x`–`2.0x`), switch subtitle tracks (`sid` / off), and switch audio tracks (`aid`) straight from the phone Cast remote overlay (`mpv` & `VLC` + speed in Browser).
- **Direct PC-to-Internet & Lazy RAR On-Demand:** For online streams (MP4/MKV/HLS with headers/cookies), remote ZIP/RAR Store (`-m0` direct byte-slice), and compressed remote RARs (`rarMeta` lazy extraction on episode switch), the PC fetches directly from the upstream source without hopping through the phone, keeping playback smooth even when the phone screen is off.
- **Resilient & Instant Start:** Configures `mpv` reconnect/cache flags (`384 MiB`), up to 8× HTTP `Range` auto-resume in `proxy_cast_stream`, and progressive Cast headers (`Accept-Ranges: none` while RAR extraction is still running) so `mpv` begins playback immediately instead of blocking on MKV Cues at EOF.

### 3. Direct PC Downloads, Save Buffered RAR & Phone-to-PC Transfer (`pc_transfer.py`)
- **Save Buffered RAR to PC (`POST /api/session/<sid>/save-to-pc`):** Instantly copies an extracted RAR episode from PC temp cache to `~/Downloads/SuzuDownloader` (or custom `--save-dir`) with zero re-downloading; if buffering is still in progress, automatically saves once it reaches 100%.
- **Direct PC-to-Internet Download (`POST /api/pc/download`):** Triggered straight from the Android Media Sniffer ("Download Directly to PC"), letting the PC download large MP4/MKV/ZIP/RAR/HLS files directly with captured session headers & cookies while saving phone storage and battery.
- **1-Tap Send from Phone to PC (`POST /api/pc/upload`):** Streams local downloaded files from Android History directly to `~/Downloads/SuzuDownloader` over local Wi-Fi in constant-memory chunks, monitored live on `/dashboard`.

## Module Structure

All five Python files must remain together in the `suzu-rar-relay/` folder:
- `relay.py` — CLI entrypoint (`main`), `RelayManager`, HTTP server (`make_handler`, `ThreadingHttpServer`), and UDP discovery responder.
- `rar_engine.py` — `NativeLibArchive`, `KeepAliveRangeClient`, `SlidingWindowVirtualSource`, `MkvClusterScanner`, `RelaySession`, and byte-range utilities.
- `cast_manager.py` — Desktop player discovery, `CAST_WEB_PLAYER_HTML`, `CastManager`, HLS manifest rewriting, and `proxy_cast_stream`.
- `pc_transfer.py` — `PcFileTransferManager` for permanent PC saves, direct PC-to-Internet downloads (HTTP/HTTPS + HLS), and chunked Android-to-PC streaming uploads.
- `dashboard.py` — Built-in Web Dashboard (`/dashboard`) showing disk headroom, active Cast, RAR streams, and PC transfers/downloads.

## Quick Start

1. **Permanent Auto-Start Mode (Recommended on Windows):**
   - Right-click `install-autostart.bat` → **Run as administrator** (also opens Windows Firewall rules for local Wi-Fi on TCP `8765` & UDP `48765`).
   - Runs silently in the background and starts automatically with Windows.
   - Run `uninstall-autostart.bat` to stop and remove auto-start.
2. **Manual / Live Log Mode:**
   - Double-click `start-relay.bat` (or run `python relay.py`; optionally pass `--mpv-path "C:\path\mpv.exe"` or `--vlc-path "C:\path\vlc.exe"`).
3. **On Android (Suzu Downloader):**
   - Ensure both phone and PC are on the **same Wi-Fi network**.
   - **RAR Streaming:** By default, **Settings → RAR Buffering Mode** is set to **Auto (PC if active ➔ Phone)** — zero IP entry required.
   - **Cast to PC:** While watching a local video, online stream, or ZIP/RAR archive in the player, tap the **Cast** icon in the top bar, choose your PC & player (`Auto`, `mpv`, `VLC`, or `Browser`), and control playback either on your PC or from the phone remote.
   - If the PC is turned off or you are away from home, Suzu Downloader seamlessly falls back to on-device multi-thread buffering.
