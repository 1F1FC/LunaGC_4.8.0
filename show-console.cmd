@echo off
setlocal
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\show-server-console.ps1" %*
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" if not "%GC_NO_PAUSE%"=="1" pause
exit /b %RC%
