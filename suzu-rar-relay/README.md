# SuzuDownloader PC/Laptop RAR Relay & Cast Companion (`suzu-rar-relay`)

Server pendamping ultra-ringan (Python 3 standar, tanpa `pip install`) agar buffering & dekompresi RAR5/RAR4 maupun **Cast video ke PC** dari **SuzuDownloader Android** berjalan otomatis dan mulus saat HP dan PC berada di Wi-Fi yang sama.

## Fitur Utama (v3)

### 1. RAR Companion Relay
- **True On-the-Fly Streaming:** Dekompresi langsung via native `libarchive` (`archiveint.dll` di Windows 11 / `libarchive.so` di Linux) sejak 512 KB pertama dengan 4 worker paralel *HTTP Keep-Alive* & *Virtual Mini-RAR Slicing* (hanya mengunduh potongan byte episode yang ditonton untuk arsip non-solid). Fallback otomatis ke `UnRAR.exe` / `7z.exe` / `bsdtar` jika `libarchive` tidak tersedia.
- **Auto-Discovery UDP (Port `48765`):** HP otomatis menemukan PC saat mulai memutar RAR atau membuka pemilih Cast (plus *pre-warm* saat aplikasi dibuka) tanpa perlu mengetik IP.
- **Progressive MKV Cluster Indexing (`MkvClusterScanner`):** Memindai header EBML `Cluster` + `Timecode` secara inkremental (melewati *Attachments*/font) dan mengirimnya ke HP lewat `/api/progress/<sid>?fromCluster=N` agar kamu bisa langsung skip maju/mundur pada bagian yang sudah ter-buffer sebelum 100%.
- **Anti-Putus & Proteksi Sesi Aktif:** Pelacakan `active_streams` memastikan *auto-cleanup* (TTL idle 30 menit) tidak pernah menghapus sesi yang sedang ditonton, dilengkapi `TCP_NODELAY`, `SO_KEEPALIVE`, serta dukungan penuh untuk mode **Maraton Pintar** dan **PC Fast-Pull ke Cache HP** di SuzuDownloader Android.

### 2. Cast ke PC (`mpv` / `VLC` / Built-in Web Player)
- **Deteksi Otomatis Pemutar PC:** Otomatis mendeteksi **`mpv`** (termasuk build portabel Windows di `Downloads`/`Desktop`/`scoop`/Registry), **`VLC`**, dan fallback **Browser PC** (`/cast` dengan HTML5 + `hls.js`) tanpa konfigurasi manual. Path kustom juga dapat ditentukan lewat `--mpv-path` atau `--vlc-path`.
- **Native Playlist, Prev/Next & Auto-Next di PC:** Seluruh daftar episode dikirim sekaligus sebagai playlist (`/api/cast/playlist/<id>.m3u` & `/api/cast/item/<id>/<idx>/<nama>`), sehingga tombol **`|<` / `>|`**, daftar playlist, dan **Auto-Next** bekerja langsung di `mpv`, `VLC`, maupun Browser PC — lengkap dengan sinkronisasi episode dua arah ke HP (termasuk pemulihan status otomatis setelah HP *sleep*).
- **Direct PC-to-Internet & Lazy RAR On-Demand:** Untuk stream online (MP4/MKV/HLS ber-header/cookie), arsip remote ZIP/RAR Store (`-m0` via byte-slice langsung), maupun RAR remote terkompresi (`rarMeta` on-demand saat pindah episode), PC mengunduh langsung dari sumber tanpa lewat HP sehingga tetap lancar meski layar HP mati.
- **Tahan Putus & Start Instan:** Dilengkapi flag reconnect & cache `mpv` (`384 MiB`), auto-resume HTTP `Range` hingga 8× pada proxy stream, serta mode progressive Cast (`Accept-Ranges: none` selama ekstraksi RAR masih berjalan) agar `mpv` langsung memutar tanpa tertahan membaca Cues MKV di akhir file.

## Cara Pakai (Sekali Klik)

1. **Mode Otomatis Permanen (Direkomendasikan):**
   - Klik kanan `install-autostart.bat` → **Run as administrator** (supaya sekaligus membuka Windows Firewall untuk Wi-Fi rumah, TCP `8765` & UDP `48765`).
   - Relay langsung berjalan diam-diam di background dan otomatis nyala setiap Windows dinyalakan.
   - Untuk mematikan & mencabut auto-start, jalankan `uninstall-autostart.bat`.
2. **Mode Coba / Lihat Log Langsung:**
   - Double-click `start-relay.bat` (atau jalankan `python relay.py` — opsional tambahkan `--mpv-path "C:\path\mpv.exe"` atau `--vlc-path "C:\path\vlc.exe"`).
3. **Di HP (SuzuDownloader):**
   - Pastikan HP & PC terhubung ke **Wi-Fi yang sama**.
   - **Streaming RAR:** Secara default, **Pengaturan → Mode Buffering RAR** sudah di **Otomatis (PC jika aktif ➔ HP)** — tidak perlu mengetik IP sama sekali.
   - **Cast ke PC:** Saat memutar video lokal, stream online, atau arsip ZIP/RAR di Player, ketuk ikon **Cast** di pojok atas, pilih PC & pemutar (`Otomatis`, `mpv`, `VLC`, atau `Browser PC`), lalu kendalikan langsung dari PC atau lewat Remote di HP.
   - Jika suatu saat PC mati atau kamu sedang di luar rumah, SuzuDownloader otomatis kembali memakai buffering di HP (Multi-Thread).
