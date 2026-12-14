@echo off
rem Builds Shimeji-ee: the jar, Shimeji-ee.exe and a ready-to-run folder and zip in target\.
rem Needs JDK 21 or newer. It is found by itself: JAVA_HOME if it is 21+, else a JDK in
rem jabba (%USERPROFILE%\.jabba\jdk), else the one inside Android Studio. Set SHIMEJI_JAVA_HOME
rem to force one. Your JAVA_HOME is only changed inside this build, never for the system.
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
call "%~dp0mvnw.cmd" -B clean package
if errorlevel 1 (
  echo.
  echo Build failed.
  pause
  exit /b 1
)
echo.
echo Done. Ready to run:
for /d %%D in (target\Shimeji-ee-*) do echo   %~dp0%%D\Shimeji-ee\Shimeji-ee.exe
for %%Z in (target\Shimeji-ee-*.zip) do echo   zip: %~dp0%%Z
exit /b 0

:findjava
set "JAVA21="
if defined SHIMEJI_JAVA_HOME call :check "%SHIMEJI_JAVA_HOME%"
if not defined JAVA21 if defined JAVA_HOME call :check "%JAVA_HOME%"
if not defined JAVA21 for /d %%J in ("%USERPROFILE%\.jabba\jdk\*") do if not defined JAVA21 call :check "%%~fJ"
if not defined JAVA21 call :check "%ProgramFiles%\Android\Android Studio\jbr"
exit /b 0

:check
rem A JDK folder whose "release" file says JAVA_VERSION="21" or newer
if exist "%~1\release" findstr /r /c:"JAVA_VERSION=\"2[1-9]" /c:"JAVA_VERSION=\"[3-9][0-9]" "%~1\release" >nul 2>&1 && if exist "%~1\bin\javac.exe" set "JAVA21=%~1"
exit /b 0
