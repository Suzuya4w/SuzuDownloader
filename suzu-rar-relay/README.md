# SuzuDownloader PC/Laptop RAR Relay (`suzu-rar-relay`)

Server pendamping ultra-ringan (Python 3 standar, tanpa `pip install`) agar buffering & dekompresi RAR5/RAR4 di **SuzuDownloader Android** bisa otomatis diproses oleh PC/Laptop saat berada di Wi-Fi yang sama.

## Fitur Utama (v2)

- **True On-the-Fly Streaming:** Dekompresi langsung via native `libarchive` (`archiveint.dll` di Windows 11 / `libarchive.so` di Linux) sejak 512 KB pertama dengan 4 worker paralel *HTTP Keep-Alive* & *Virtual Mini-RAR Slicing* (hanya mengunduh potongan byte episode yang ditonton untuk arsip non-solid). Fallback otomatis ke `UnRAR.exe` / `7z.exe` / `bsdtar` jika `libarchive` tidak tersedia.
- **Auto-Discovery UDP (Port `48765`):** HP otomatis menemukan PC saat mulai memutar RAR (plus *pre-warm* saat aplikasi dibuka) tanpa perlu mengetik IP atau membuka Pengaturan.
- **Progressive MKV Cluster Indexing (`MkvClusterScanner`):** Memindai header EBML `Cluster` + `Timecode` secara inkremental (melewati *Attachments*/font) dan mengirimnya ke HP lewat `/api/progress/<sid>?fromCluster=N` agar kamu bisa langsung skip maju/mundur pada bagian yang sudah ter-buffer sebelum 100%.
- **Anti-Putus & Proteksi Sesi Aktif:** Pelacakan `active_streams` memastikan *auto-cleanup* (TTL idle 30 menit) tidak pernah menghapus sesi yang sedang ditonton, dilengkapi `TCP_NODELAY`, `SO_KEEPALIVE`, serta dukungan penuh untuk mode **Maraton Pintar** dan **PC Fast-Pull ke Cache HP** di SuzuDownloader Android.

## Cara Pakai (Sekali Klik)

1. **Mode Otomatis Permanen (Direkomendasikan):**
   - Klik kanan `install-autostart.bat` → **Run as administrator** (supaya sekaligus membuka Windows Firewall untuk Wi-Fi rumah, TCP `8765` & UDP `48765`).
   - Relay langsung berjalan diam-diam di background dan otomatis nyala setiap Windows dinyalakan.
   - Untuk mematikan & mencabut auto-start, jalankan `uninstall-autostart.bat`.
2. **Mode Coba / Lihat Log Langsung:**
   - Double-click `start-relay.bat` (atau jalankan `python relay.py` di terminal).
3. **Di HP (SuzuDownloader):**
   - Pastikan HP & PC terhubung ke **Wi-Fi yang sama**.
   - Secara default, **Pengaturan → Mode Buffering RAR** sudah di **Otomatis (PC jika aktif ➔ HP)** — kamu tidak perlu mengetik IP sama sekali!
   - Di **Pengaturan → Strategi Cache & Maraton RAR**, kamu bisa memilih **On-the-Fly**, **Maraton Pintar** (auto-siapkan episode berikutnya di PC), atau **PC Fast-Pull ke Cache HP** (HP menyedot hasil ekstrak dari PC secepat Wi-Fi LAN agar kebal putus Wi-Fi/PC mati).
   - Kalau ingin cek koneksi manual, buka **Pengaturan → Mode Buffering RAR → Scan PC Otomatis**.
   - Jika suatu saat PC mati atau kamu sedang di luar rumah, SuzuDownloader otomatis kembali memakai buffering di HP (Multi-Thread).
