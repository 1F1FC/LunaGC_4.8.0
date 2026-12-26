@echo off
setlocal DisableDelayedExpansion
pushd "%~dp0"
if errorlevel 1 exit /b 1
title Grasscutter
call "%~dp0start_config.cmd"
if errorlevel 1 (
    set "GC_EXIT_CODE=1"
    goto :finish
)
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\start-server.ps1" %*
set "GC_EXIT_CODE=%ERRORLEVEL%"
:finish
if not "%GC_EXIT_CODE%"=="0" if not "%GC_NO_PAUSE%"=="1" pause
popd
exit /b %GC_EXIT_CODE%
