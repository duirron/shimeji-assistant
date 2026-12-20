@echo off
rem Builds Shimeji-ee: the jar, Shimeji-ee.exe and a ready-to-run folder and zip in target\.
rem Needs JDK 21 or newer. It is found by itself: JAVA_HOME if it is 21+, else a JDK in
rem jabba (%USERPROFILE%\.jabba\jdk) or in Program Files (Temurin, Oracle, Microsoft, Zulu), else
rem the one inside Android Studio. Set SHIMEJI_JAVA_HOME to force one. Your JAVA_HOME is only changed
rem inside this build, never for the system.
setlocal
cd /d "%~dp0"
call :findjava
if not defined JAVA21 (
  echo No JDK 21 or newer found. Install one, or set SHIMEJI_JAVA_HOME to its folder.
  pause
  exit /b 1
)
echo Using Java in %JAVA21%
set "JAVA_HOME=%JAVA21%"
call "%~dp0mvnw.cmd" -B clean
rem The remote screen while Windows is locked: a small service, made with the C# compiler of Windows.
rem It goes in every package but is only installed when the person asks for it (it needs the administrator)
if not errorlevel 1 call "%~dp0integrations\telatravada\compilar.cmd" "%~dp0target\telatravada"
if not errorlevel 1 call "%~dp0mvnw.cmd" -B package
if errorlevel 1 (
  echo.
  echo Build failed.
  pause
  exit /b 1
)
if /i "%~1"=="instalador" goto :installer
echo.
echo Done. Ready to run:
for /d %%D in (target\Shimeji-ee-*) do echo   %~dp0%%D\Shimeji-ee\Shimeji-ee.exe
for %%Z in (target\Shimeji-ee-*.zip) do echo   zip: %~dp0%%Z
exit /b 0

:installer
rem "build.cmd instalador": a zip for another computer, with its own Java (jlink), so
rem nothing has to be installed there. Unzip it and run Instalar.cmd.
set "BUILT="
for /d %%D in ("target\Shimeji-ee-*") do if exist "%%D\Shimeji-ee\Shimeji-ee.exe" set "BUILT=%%~fD\Shimeji-ee"
if not defined BUILT (
  echo Build output not found.
  exit /b 1
)
set "STAGE=target\instalador"
if exist "%STAGE%" rmdir /s /q "%STAGE%"
robocopy "%BUILT%" "%STAGE%\Shimeji-ee" /E /NFL /NDL /NJH /NJS /NP /XF *.log *.lck >nul
if errorlevel 8 exit /b 1
rem The Java runtime: Eclipse Temurin 21 JRE for 64-bit Windows, downloaded once from Adoptium
rem (checked against its SHA-256) and kept in %LOCALAPPDATA%\Shimeji-ee-build
echo Getting the Java runtime for the installer...
powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "$ErrorActionPreference = 'Stop'; $ProgressPreference = 'SilentlyContinue'; $cache = Join-Path $env:LOCALAPPDATA 'Shimeji-ee-build'; New-Item -ItemType Directory -Force $cache | Out-Null;" ^
  "$info = (Invoke-RestMethod 'https://api.adoptium.net/v3/assets/latest/21/hotspot?architecture=x64&image_type=jre&os=windows&vendor=eclipse')[0].binary.package;" ^
  "$zip = Join-Path $cache $info.name;" ^
  "if (-not (Test-Path $zip)) { Write-Host ('Downloading ' + $info.name); Invoke-WebRequest $info.link -OutFile ($zip + '.part'); Move-Item ($zip + '.part') $zip };" ^
  "if ((Get-FileHash $zip -Algorithm SHA256).Hash -ne $info.checksum.ToUpper()) { Remove-Item $zip; throw 'Java download does not match its SHA-256' };" ^
  "$tmp = Join-Path $cache 'unzip'; if (Test-Path $tmp) { Remove-Item -Recurse -Force $tmp }; Expand-Archive $zip $tmp;" ^
  "Move-Item (Get-ChildItem $tmp -Directory | Select-Object -First 1).FullName '%STAGE%\Shimeji-ee\runtime'; Remove-Item -Recurse -Force $tmp"
if errorlevel 1 (
  echo Could not get the Java runtime.
  exit /b 1
)
rem Your server's address goes along (never the token): the other computer asks its name and the password
powershell -NoProfile -Command ^
  "$f = Join-Path $env:USERPROFILE '.shimeji-notify\notify.properties'; if (-not (Test-Path $f)) { exit 0 };" ^
  "$keep = Get-Content $f -Encoding UTF8 | Where-Object { $_ -match '^\s*servidor\.url\s*=\s*\S' };" ^
  "if ($keep) { Set-Content -Path '%STAGE%\Shimeji-ee\conf\servidor.properties' -Value $keep -Encoding ASCII; Write-Host 'Server address included in the installer (the password is asked there).' }" ^
  "else { Write-Host 'No server set up here yet (right-click the shimeji > Conectar ao servidor): the installer will ask for it.' }"
copy /y "integrations\instalador\Instalar.cmd" "%STAGE%\Instalar.cmd" >nul
copy /y "integrations\instalador\LEIA-ME.txt" "%STAGE%\LEIA-ME.txt" >nul
if exist "target\Shimeji-ee-instalador.zip" del "target\Shimeji-ee-instalador.zip"
powershell -NoProfile -Command "Compress-Archive -Path '%STAGE%\*' -DestinationPath 'target\Shimeji-ee-instalador.zip'"
if errorlevel 1 exit /b 1
rem One file to send: Aizen.exe, a self-extracting package made by IExpress (part of Windows)
rem that unpacks to a temporary folder and runs Instalar.cmd. It holds no password or token.
set "EXEDIR=%~dp0target\aizen-exe"
if exist "%EXEDIR%" rmdir /s /q "%EXEDIR%"
mkdir "%EXEDIR%"
copy /y "integrations\instalador\Instalar.cmd" "%EXEDIR%\Instalar.cmd" >nul
powershell -NoProfile -Command "Compress-Archive -Path '%STAGE%\Shimeji-ee' -DestinationPath '%EXEDIR%\Shimeji-ee.zip'"
if errorlevel 1 exit /b 1
powershell -NoProfile -Command "(Get-Content 'integrations\instalador\aizen.sed.template') -replace '__TARGET__', '%~dp0target\Aizen.exe' -replace '__DIR__', '%EXEDIR%' | Set-Content '%EXEDIR%\aizen.sed' -Encoding ASCII"
if exist "target\Aizen.exe" del "target\Aizen.exe"
echo Packing Aizen.exe (takes a couple of minutes)...
rem Tried a few times: right after the zip is written, the antivirus may still be reading it
powershell -NoProfile -Command "for ($i = 1; $i -le 4 -and -not (Test-Path 'target\Aizen.exe'); $i++) { if ($i -gt 1) { Write-Host 'Trying again...'; Start-Sleep -Seconds 20 }; Start-Process ($env:SystemRoot + '\System32\iexpress.exe') -ArgumentList '/N','/Q','%EXEDIR%\aizen.sed' -Wait }"
if not exist "target\Aizen.exe" (
  echo Could not make Aizen.exe.
  exit /b 1
)
powershell -NoProfile -Command "$h = (Get-FileHash 'target\Aizen.exe' -Algorithm SHA256).Hash; Set-Content 'target\Aizen.exe.sha256.txt' ($h + '  Aizen.exe') -Encoding ASCII; Write-Host ('SHA-256: ' + $h)"
echo.
echo One file to send: %~dp0target\Aizen.exe
echo (or the zip: %~dp0target\Shimeji-ee-instalador.zip, unzip and run Instalar.cmd)
exit /b 0

:findjava
set "JAVA21="
if defined SHIMEJI_JAVA_HOME call :check "%SHIMEJI_JAVA_HOME%"
if not defined JAVA21 if defined JAVA_HOME call :check "%JAVA_HOME%"
if not defined JAVA21 for /d %%J in ("%USERPROFILE%\.jabba\jdk\*") do if not defined JAVA21 call :check "%%~fJ"
if not defined JAVA21 for /d %%J in ("%ProgramFiles%\Eclipse Adoptium\jdk-*") do if not defined JAVA21 call :check "%%~fJ"
if not defined JAVA21 for /d %%J in ("%ProgramFiles%\Java\jdk-*") do if not defined JAVA21 call :check "%%~fJ"
if not defined JAVA21 for /d %%J in ("%ProgramFiles%\Microsoft\jdk-*") do if not defined JAVA21 call :check "%%~fJ"
if not defined JAVA21 for /d %%J in ("%ProgramFiles%\Zulu\jdk-*") do if not defined JAVA21 call :check "%%~fJ"
if not defined JAVA21 call :check "%ProgramFiles%\Android\Android Studio\jbr"
exit /b 0

:check
rem A JDK folder whose "release" file says JAVA_VERSION="21" or newer
if exist "%~1\release" findstr /r /c:"JAVA_VERSION=\"2[1-9]" /c:"JAVA_VERSION=\"[3-9][0-9]" "%~1\release" >nul 2>&1 && if exist "%~1\bin\javac.exe" set "JAVA21=%~1"
exit /b 0
