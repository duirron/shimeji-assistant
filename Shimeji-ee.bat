@echo off
rem Closes Shimeji-ee if it is open, builds it and installs it in %LOCALAPPDATA%\Shimeji-ee, with shortcuts in the
rem Start menu and in Startup (so it opens when Windows starts). Then shows Shimeji-ee.exe
rem for you to run. Your settings (conf\settings.properties) in the installed copy are kept.
setlocal
cd /d "%~dp0"
set "INSTALL=%LOCALAPPDATA%\Shimeji-ee"

rem If Shimeji-ee is running, close it to update it (it is opened again at the end)
set "WASRUNNING="
powershell -NoProfile -Command "$p = Get-CimInstance Win32_Process -Filter \"Name='javaw.exe' OR Name='java.exe'\" | Where-Object { $_.CommandLine -like '*Shimeji-ee.jar*' }; if ($p) { $p | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }; Start-Sleep -Seconds 2; exit 1 }"
if errorlevel 1 (
  set "WASRUNNING=1"
  echo Shimeji-ee was running: closed it to update it.
)

rem Builds, and also makes target\Aizen.exe: one file to send to another computer
call "%~dp0build.cmd" instalador
if errorlevel 1 exit /b 1

set "BUILT="
for /d %%D in ("target\Shimeji-ee-*") do if exist "%%D\Shimeji-ee\Shimeji-ee.exe" set "BUILT=%%~fD\Shimeji-ee"
if not defined BUILT (
  echo Build output not found.
  pause
  exit /b 1
)

echo.
echo Installing in %INSTALL% ...
if exist "%INSTALL%\conf\settings.properties" (
  robocopy "%BUILT%" "%INSTALL%" /E /NFL /NDL /NJH /NJS /NP /XF settings.properties *.log *.lck >nul
) else (
  robocopy "%BUILT%" "%INSTALL%" /E /NFL /NDL /NJH /NJS /NP /XF *.log *.lck >nul
)
if errorlevel 8 (
  echo Could not copy the files to %INSTALL%.
  pause
  exit /b 1
)

rem Shortcuts: Start menu, and Startup so Shimeji-ee opens when Windows starts
powershell -NoProfile -Command ^
  "$s = New-Object -ComObject WScript.Shell;" ^
  "foreach ($f in @([Environment]::GetFolderPath('Programs'), [Environment]::GetFolderPath('Startup'))) {" ^
  "  $l = $s.CreateShortcut((Join-Path $f 'Shimeji-ee.lnk'));" ^
  "  $l.TargetPath = '%INSTALL%\Shimeji-ee.exe'; $l.WorkingDirectory = '%INSTALL%';" ^
  "  $l.IconLocation = '%INSTALL%\Shimeji-ee.exe,0'; $l.Description = 'Shimeji-ee'; $l.Save() }"

echo.
echo Done: %INSTALL%\Shimeji-ee.exe
echo It also opens by itself when Windows starts (shortcut in Startup) and is in the Start menu.
if defined WASRUNNING (
  start "" "%INSTALL%\Shimeji-ee.exe"
  echo Shimeji-ee opened again.
) else (
  explorer /select,"%INSTALL%\Shimeji-ee.exe"
)
exit /b 0
