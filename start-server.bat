@echo off
rem ---------------------------------------------------------------------------
rem  SpeedrunImpostor test server launcher
rem
rem    start-server.bat            build the plugin, install it, start the server
rem    start-server.bat nobuild    start with the jar that is already installed
rem    start-server.bat fresh      delete the world first (new seed), then start
rem
rem  Join from Minecraft 26.3 at:  localhost
rem  Stop the server by typing:    stop
rem ---------------------------------------------------------------------------
setlocal EnableExtensions
title SpeedrunImpostor test server

set "ROOT=%~dp0"
set "SERVER_DIR=%ROOT%test-server"
rem The jar carries its version in its name; the test server always gets it as speedrunimpostor.jar.
set "BUILT_JAR=%ROOT%target\speedrunimpostor.jar"
for %%F in ("%ROOT%target\speedrunimpostor-*.jar") do set "BUILT_JAR=%%F"
set "MEMORY=3G"

set "PAPER_URL=https://fill-data.papermc.io/v1/objects/f9df8e19f4bdee97dbded48095391ea69c64342a4e19624db4f5e0d0136dfe0b/paper-26.3-253.jar"
set "PAPER_SHA256=f9df8e19f4bdee97dbded48095391ea69c64342a4e19624db4f5e0d0136dfe0b"

set "BUILD=1"
set "FRESH=0"

:parse_args
if "%~1"=="" goto args_done
if /i "%~1"=="nobuild" (set "BUILD=0" & shift & goto parse_args)
if /i "%~1"=="fresh"   (set "FRESH=1" & shift & goto parse_args)
echo Unknown option: %~1
echo Usage: start-server.bat [nobuild] [fresh]
goto fail

:args_done
cd /d "%ROOT%"

rem ---- Java ----------------------------------------------------------------
set "JAVA=java"
if exist "C:\Program Files\Java\jdk-25\bin\java.exe" set "JAVA=C:\Program Files\Java\jdk-25\bin\java.exe"
"%JAVA%" -version >nul 2>nul
if errorlevel 1 (
    echo [!] Java was not found. Paper 26.3 needs Java 25.
    goto fail
)

rem ---- Is the server already running? ---------------------------------------
netstat -ano -p TCP | findstr /r /c:":25565 .*LISTENING" >nul
if not errorlevel 1 (
    echo [!] Something is already listening on port 25565.
    echo     If the test server is still open, type "stop" in its window first.
    goto fail
)

rem ---- Build the plugin ------------------------------------------------------
if "%BUILD%"=="0" goto install
where mvn >nul 2>nul
if errorlevel 1 (
    echo [!] Maven is not on PATH, skipping the build and using the existing jar.
    goto install
)
echo [1/3] Building the plugin...
call mvn -q clean package
if errorlevel 1 (
    echo.
    echo [!] The build failed. Fix the errors above and run this again.
    goto fail
)

:install
echo [2/3] Installing the plugin...
if not exist "%SERVER_DIR%\plugins" mkdir "%SERVER_DIR%\plugins"
if exist "%BUILT_JAR%" (
    copy /y "%BUILT_JAR%" "%SERVER_DIR%\plugins\speedrunimpostor.jar" >nul
    if errorlevel 1 (
        echo [!] Could not copy the plugin jar into test-server\plugins.
        echo     Is the server still running in another window?
        goto fail
    )
) else (
    if not exist "%SERVER_DIR%\plugins\speedrunimpostor.jar" (
        echo [!] No plugin jar found. Run this without "nobuild" to build it.
        goto fail
    )
)

rem ---- Paper ---------------------------------------------------------------
if exist "%SERVER_DIR%\paper.jar" goto have_paper
echo       Downloading Paper 26.3...
curl -fsSL -A "paper-test-server-setup/1.0" -o "%SERVER_DIR%\paper.jar" "%PAPER_URL%"
if errorlevel 1 (
    echo [!] Could not download Paper. Check your connection and try again.
    goto fail
)
certutil -hashfile "%SERVER_DIR%\paper.jar" SHA256 | findstr /i /x "%PAPER_SHA256%" >nul
if errorlevel 1 (
    del "%SERVER_DIR%\paper.jar"
    echo [!] The Paper download did not match its checksum and was deleted.
    goto fail
)

:have_paper
findstr /i /r /c:"^eula=true" "%SERVER_DIR%\eula.txt" >nul 2>nul
if errorlevel 1 (
    echo [!] The Minecraft EULA has not been accepted for this server.
    echo     Read https://aka.ms/MinecraftEULA and, if you agree, put this line in
    echo     test-server\eula.txt:   eula=true
    goto fail
)

rem ---- Optional: new world -------------------------------------------------
if "%FRESH%"=="0" goto launch
echo.
echo This deletes the test server's world so a new one is generated.
set "ANSWER="
set /p "ANSWER=Type Y to continue: "
if /i not "%ANSWER%"=="Y" (
    echo Keeping the existing world.
    goto launch
)
for %%W in (world world_nether world_the_end) do (
    if exist "%SERVER_DIR%\%%W" rmdir /s /q "%SERVER_DIR%\%%W"
)
if exist "%SERVER_DIR%\plugins\SpeedrunImpostor\active-match.yml" del "%SERVER_DIR%\plugins\SpeedrunImpostor\active-match.yml"
echo World deleted.

:launch
echo [3/3] Starting Paper...  (join at "localhost", type "stop" to shut down)
echo.
cd /d "%SERVER_DIR%"
"%JAVA%" -Xms1G -Xmx%MEMORY% -jar paper.jar --nogui
echo.
echo Server stopped.
pause
exit /b 0

:fail
echo.
pause
exit /b 1
