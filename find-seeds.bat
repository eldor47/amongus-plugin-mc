@echo off
rem ---------------------------------------------------------------------------
rem  Seed finder for SpeedrunImpostor (Minecraft Java 26.3)
rem
rem    find-seeds.bat            search until 10 seeds are found
rem    find-seeds.bat 25         search until 25 seeds are found
rem    find-seeds.bat nobuild    use the finder jar that is already built
rem    find-seeds.bat ownpaper   use a copy of Paper of its own, not the test server's
rem
rem  It runs a small server of its own in tools\seedfinder\server (port 25597,
rem  nobody can join it), builds a throwaway world for every promising seed and
rem  writes the good ones to found-seeds.txt next to this file.
rem
rem  What counts as a good seed:  tools\seedfinder\server\plugins\SeedFinder\config.yml
rem  Stop early by typing:        stop
rem ---------------------------------------------------------------------------
setlocal EnableExtensions
title SpeedrunImpostor seed finder

set "ROOT=%~dp0"
set "TOOL=%ROOT%tools\seedfinder"
set "SERVER_DIR=%TOOL%\server"
set "BUILT_JAR=%TOOL%\target\seedfinder.jar"
set "DONOR=%ROOT%test-server"
set "RESULTS=%SERVER_DIR%\plugins\SeedFinder\found-seeds.txt"
set "MEMORY=3G"

set "PAPER_URL=https://fill-data.papermc.io/v1/objects/f9df8e19f4bdee97dbded48095391ea69c64342a4e19624db4f5e0d0136dfe0b/paper-26.3-253.jar"
set "PAPER_SHA256=f9df8e19f4bdee97dbded48095391ea69c64342a4e19624db4f5e0d0136dfe0b"

set "BUILD=1"
set "OWN_PAPER=0"
set "COUNT="

:parse_args
if "%~1"=="" goto args_done
if /i "%~1"=="nobuild" (set "BUILD=0" & shift & goto parse_args)
if /i "%~1"=="ownpaper" (set "OWN_PAPER=1" & shift & goto parse_args)
echo %~1| findstr /r "^[1-9][0-9]*$" >nul
if not errorlevel 1 (set "COUNT=%~1" & shift & goto parse_args)
echo Unknown option: %~1
echo Usage: find-seeds.bat [number of seeds] [nobuild] [ownpaper]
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

rem ---- Already running? ------------------------------------------------------
netstat -ano -p TCP | findstr /r /c:":25597 .*LISTENING" >nul
if not errorlevel 1 (
    echo [!] The seed finder is already running in another window.
    goto fail
)

rem ---- Build the finder ------------------------------------------------------
if "%BUILD%"=="0" goto prepare
where mvn >nul 2>nul
if errorlevel 1 (
    echo [!] Maven is not on PATH, skipping the build and using the existing jar.
    goto prepare
)
echo [1/3] Building the seed finder...
call mvn -q -f "%TOOL%\pom.xml" clean package
if errorlevel 1 (
    echo.
    echo [!] The build failed. Fix the errors above and run this again.
    goto fail
)

:prepare
if not exist "%BUILT_JAR%" (
    echo [!] No seed finder jar found. Run this without "nobuild" to build it.
    goto fail
)
echo [2/3] Preparing the search server...
if not exist "%SERVER_DIR%\plugins\SeedFinder" mkdir "%SERVER_DIR%\plugins\SeedFinder"
copy /y "%BUILT_JAR%" "%SERVER_DIR%\plugins\seedfinder.jar" >nul
if errorlevel 1 (
    echo [!] Could not copy the finder jar. Is the seed finder still running?
    goto fail
)
if not exist "%SERVER_DIR%\plugins\SeedFinder\config.yml" (
    copy /y "%TOOL%\src\main\resources\config.yml" "%SERVER_DIR%\plugins\SeedFinder\config.yml" >nul
)

rem ---- Paper: the test server's own files when it has all of them --------------
rem  Paper looks for its libraries, versions and cache in bundlerRepoDir. Worlds, plugins,
rem  settings and logs stay in the folder it is started from, which is the search server's.
set "PAPER=paper.jar"
set "PAPER_ARG="
if "%OWN_PAPER%"=="1" goto own_paper
for %%F in (paper.jar libraries versions cache) do if not exist "%DONOR%\%%F" goto own_paper
set "PAPER=%DONOR%\paper.jar"
set PAPER_ARG="-DbundlerRepoDir=%DONOR%"
goto have_paper

rem ---- or a copy of its own: from the test server, or downloaded --------------
:own_paper
if exist "%SERVER_DIR%\paper.jar" goto have_paper
if exist "%DONOR%\paper.jar" (
    copy /y "%DONOR%\paper.jar" "%SERVER_DIR%\paper.jar" >nul
    for %%D in (libraries versions cache) do (
        if exist "%DONOR%\%%D" xcopy /e /i /q /y "%DONOR%\%%D" "%SERVER_DIR%\%%D" >nul
    )
    goto have_paper
)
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
rem ---- EULA: the same answer as the test server ------------------------------
if exist "%SERVER_DIR%\eula.txt" goto have_eula
findstr /i /r /c:"^eula=true" "%DONOR%\eula.txt" >nul 2>nul
if not errorlevel 1 copy /y "%DONOR%\eula.txt" "%SERVER_DIR%\eula.txt" >nul
:have_eula
findstr /i /r /c:"^eula=true" "%SERVER_DIR%\eula.txt" >nul 2>nul
if errorlevel 1 (
    echo [!] The Minecraft EULA has not been accepted for the search server.
    echo     Read https://aka.ms/MinecraftEULA and, if you agree, put this line in
    echo     tools\seedfinder\server\eula.txt:   eula=true
    goto fail
)

if exist "%SERVER_DIR%\server.properties" goto launch
(
    echo server-port=25597
    echo server-ip=127.0.0.1
    echo white-list=true
    echo enforce-whitelist=true
    echo max-players=1
    echo view-distance=3
    echo simulation-distance=3
    echo difficulty=peaceful
    echo spawn-protection=0
) > "%SERVER_DIR%\server.properties"

:launch
set "COUNT_ARG="
if not "%COUNT%"=="" set "COUNT_ARG=-Dseedfinder.count=%COUNT%"
echo [3/3] Searching...  (type "stop" to end early; what is found so far is kept)
echo.
cd /d "%SERVER_DIR%"
"%JAVA%" -Xms1G -Xmx%MEMORY% -Dseedfinder.auto=true %COUNT_ARG% %PAPER_ARG% -jar "%PAPER%" --nogui
cd /d "%ROOT%"
echo.
if not exist "%RESULTS%" (
    echo No seeds have been found yet.
    goto done
)
copy /y "%RESULTS%" "%ROOT%found-seeds.txt" >nul
echo ---------------------------------------------------------------------------
type "%ROOT%found-seeds.txt"
echo ---------------------------------------------------------------------------
echo The list above is saved in %ROOT%found-seeds.txt

:done
pause
exit /b 0

:fail
echo.
pause
exit /b 1
