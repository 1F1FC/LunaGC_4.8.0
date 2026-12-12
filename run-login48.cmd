@echo off
setlocal
chcp 65001 >nul
cd /d "%~dp0"
title Grasscutter 4.8 - Server Console
if not defined GC_JAVA_EXE set "GC_JAVA_EXE=C:\Program Files\Microsoft\jdk-17.0.19.10-hotspot\bin\java.exe"

if not exist "%GC_JAVA_EXE%" (
    echo Java 17 was not found. Update GC_JAVA_EXE in this script.
    pause
    exit /b 1
)
if not exist "%~dp0grasscutter-login48-v80.jar" (
    echo grasscutter-login48-v80.jar was not found next to this script.
    pause
    exit /b 1
)

echo 服务端指令控制台（4.8）
echo 加载完成后，直接输入指令并按回车；也支持以 / 开头的指令。
echo 查看全部指令：help    查看用法：help give    在线玩家：list    关闭服务端：stop
echo 启动前请先关闭旧服务端。
echo.
"%GC_JAVA_EXE%" -Xms512m -Xmx4g -Dfile.encoding=UTF-8 -Dgrasscutter.console.plain=true -jar "%~dp0grasscutter-login48-v80.jar" %*
set "GC_EXIT_CODE=%ERRORLEVEL%"
if "%GC_EXIT_CODE%"=="1000" set "GC_EXIT_CODE=0"
if not "%GC_EXIT_CODE%"=="0" (
    echo Server stopped with exit code %GC_EXIT_CODE%. Check logs\latest.log.
    pause
)
exit /b %GC_EXIT_CODE%
