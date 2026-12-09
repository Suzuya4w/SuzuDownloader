@echo off
setlocal
set "RELAY_DIR=%~dp0"
set "STARTUP_DIR=%APPDATA%\Microsoft\Windows\Start Menu\Programs\Startup"
set "VBS_PATH=%STARTUP_DIR%\SuzuRarRelay.vbs"

echo Memasang Auto-Start SuzuDownloader RAR Relay (berjalan diam-diam saat Windows menyala)...
(
echo Set WshShell = CreateObject("WScript.Shell"^)
echo WshShell.Run "pythonw.exe ""%RELAY_DIR%relay.py""", 0, False
) > "%VBS_PATH%"

echo Menambahkan aturan Windows Firewall (jika dijalankan sebagai Administrator)...
netsh advfirewall firewall show rule name="Suzu RAR Relay HTTP" >nul 2>&1 || netsh advfirewall firewall add rule name="Suzu RAR Relay HTTP" dir=in action=allow protocol=TCP localport=8765 profile=private >nul 2>&1
netsh advfirewall firewall show rule name="Suzu RAR Relay Discovery" >nul 2>&1 || netsh advfirewall firewall add rule name="Suzu RAR Relay Discovery" dir=in action=allow protocol=UDP localport=48765 profile=private >nul 2>&1

echo Menjalankan Suzu RAR Relay di background sekarang...
start "" pythonw.exe "%RELAY_DIR%relay.py"

echo.
echo [SELESAI] Suzu RAR Relay sudah aktif dan akan otomatis jalan setiap Windows menyala!
echo HP di Wi-Fi yang sama akan mendeteksi PC ini secara otomatis.
pause
