@echo off
chcp 65001 >nul
setlocal
echo ===== Jarvis setup for SberBox =====
echo Put this file next to adb.exe and app-debug.apk (platform-tools folder).
set /p ADDR=Enter IP:port of the TV (example 192.168.0.162:45741): 
adb connect %ADDR%
adb -s %ADDR% install -r app-debug.apk
if errorlevel 1 (
  echo Install failed. Check that app-debug.apk is in this folder.
  pause
  goto :eof
)
echo Launching app once...
adb -s %ADDR% shell monkey -p ru.example.jarvis -c android.intent.category.LEANBACK_LAUNCHER 1
timeout /t 3 >nul

set CUR=null
for /f "delims=" %%i in ('adb -s %ADDR% shell settings get secure enabled_accessibility_services') do set CUR=%%i
set SVC=ru.example.jarvis/ru.example.jarvis.JarvisService
echo Current accessibility services: %CUR%
echo %CUR% | find "ru.example.jarvis" >nul
if not errorlevel 1 goto :enabled
if "%CUR%"=="null" (
  adb -s %ADDR% shell settings put secure enabled_accessibility_services %SVC%
) else (
  adb -s %ADDR% shell settings put secure enabled_accessibility_services %CUR%:%SVC%
)
:enabled
adb -s %ADDR% shell settings put secure accessibility_enabled 1

for /f "tokens=1 delims=:" %%a in ("%ADDR%") do set IP=%%a
echo.
echo Done. On the TV you will see the address and PIN.
echo On your phone open: http://%IP%:8765
pause
