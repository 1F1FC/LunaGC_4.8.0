@rem
@rem Copyright (C) 2002-2022 MlgmXyysd All Rights Reserved.
@rem

@echo off
set "CUR_PATH=%~dp0"

@rem This will not work if your java or mitmproxy is in a different location, plugin as necessary
@rem this just saves you from changing your PATH

@rem Executable Path
@rem Note: Fill DO_NOT_CHECK_PATH if you need to run it from PATH
@rem without detecting whether the executable file exists
call "%~dp0scripts\java17.cmd"
if errorlevel 1 exit /b 1
for %%J in ("%GC_JAVA_EXE%") do set "JAVA_PATH=%%~dpJ"
set "MITMDUMP_PATH=%CUR_PATH%"
set "MONGODB_PATH=%CUR_PATH%"

@rem Utility Path
set "SERVER_JAR_PATH=%CUR_PATH%"
set "DATABASE_STORAGE_PATH=%CUR_PATH%resources\Database"

@rem Utility Name
if not defined GC_SERVER_JAR set "GC_SERVER_JAR=grasscutter-login48-v108.jar"
set "SERVER_JAR_NAME=%GC_SERVER_JAR%"
if not defined GC_JAVA_XMS set "GC_JAVA_XMS=512m"
if not defined GC_JAVA_XMX set "GC_JAVA_XMX=4g"
set "PROXY_SCRIPT_NAME=proxy"
exit /b 0
