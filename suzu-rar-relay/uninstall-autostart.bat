@echo off
setlocal
set "STARTUP_DIR=%APPDATA%\Microsoft\Windows\Start Menu\Programs\Startup"
set "VBS_PATH=%STARTUP_DIR%\SuzuRarRelay.vbs"

if exist "%VBS_PATH%" (
    del /f /q "%VBS_PATH%"
    echo Auto-Start SuzuRarRelay berhasil dihapus.
) else (
    echo Auto-Start SuzuRarRelay tidak ditemukan.
)

powershell -NoProfile -Command "Get-CimInstance Win32_Process | Where-Object { $_.CommandLine -like '*suzu-rar-relay*relay.py*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }" >nul 2>&1
echo Proses background Suzu RAR Relay (jika aktif) sudah dihentikan.
pause
