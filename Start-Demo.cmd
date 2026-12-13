@echo off
setlocal
cd /d "%~dp0"
echo Fishminer - Starting local demo. Keep this window open while playing.
echo http://127.0.0.1:8082/
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0demo\run.ps1" -Port 8082 -OpenBrowser
if errorlevel 1 pause
