@echo off
setlocal
cd /d "%~dp0"
chcp 65001 >nul
call "%~dp0scripts\java17.cmd"
if errorlevel 1 (
    if not defined GC_NO_PAUSE pause
    exit /b 1
)
if not exist "%~dp0grasscutter-login48-v87.jar" (
    echo grasscutter-login48-v87.jar was not found next to this script.
    if not defined GC_NO_PAUSE pause
    exit /b 1
)

"%GC_JAVA_EXE%" -Xms512m -Xmx4g -Dfile.encoding=UTF-8 -Dgrasscutter.console.plain=true -jar "%~dp0grasscutter-login48-v87.jar" %*
set "GC_EXIT_CODE=%ERRORLEVEL%"
if "%GC_EXIT_CODE%"=="1000" set "GC_EXIT_CODE=0"
if not "%GC_EXIT_CODE%"=="0" (
    echo Server stopped with exit code %GC_EXIT_CODE%. Check logs\latest.log.
    if not defined GC_NO_PAUSE pause
)
exit /b %GC_EXIT_CODE%
