@echo off
setlocal
cd /d "%~dp0"
chcp 65001 >nul
if not defined GC_JAVA_EXE set "GC_JAVA_EXE=C:\Program Files\Microsoft\jdk-17.0.19.10-hotspot\bin\java.exe"

if not exist "%GC_JAVA_EXE%" (
    echo Java 17 was not found. Update GC_JAVA_EXE in this script.
    pause
    exit /b 1
)
if not exist "%~dp0grasscutter-login48-v81.jar" (
    echo grasscutter-login48-v81.jar was not found next to this script.
    pause
    exit /b 1
)

"%GC_JAVA_EXE%" -Xms512m -Xmx4g -Dfile.encoding=UTF-8 -Dgrasscutter.console.plain=true -jar "%~dp0grasscutter-login48-v81.jar" %*
set "GC_EXIT_CODE=%ERRORLEVEL%"
if "%GC_EXIT_CODE%"=="1000" set "GC_EXIT_CODE=0"
if not "%GC_EXIT_CODE%"=="0" (
    echo Server stopped with exit code %GC_EXIT_CODE%. Check logs\latest.log.
    pause
)
exit /b %GC_EXIT_CODE%
