@echo off
rem Makes a new version and sends it to your server: every Aizen installs it by itself.
rem   publicar.cmd "what is new"
rem The installer (Aizen.exe) always goes along: the panel's "Baixar o Aizen" is never behind.
rem Only works on the computer that has the signing key (%USERPROFILE%\.shimeji-notify\publicar.chave).
setlocal
cd /d "%~dp0"
if not defined SHIMEJI_JAVA_HOME if exist "%ProgramFiles%\Java\jdk-24\bin\javac.exe" set "SHIMEJI_JAVA_HOME=%ProgramFiles%\Java\jdk-24"
call "%~dp0build.cmd" instalador
if errorlevel 1 exit /b 1
set "PACKAGE="
for %%Z in ("target\Shimeji-ee-*.zip") do if /i not "%%~nxZ"=="Shimeji-ee-instalador.zip" set "PACKAGE=%%~fZ"
if not defined PACKAGE (
  echo Package not found.
  exit /b 1
)
set "JAVA=java"
if defined SHIMEJI_JAVA_HOME set "JAVA=%SHIMEJI_JAVA_HOME%\bin\java"
"%JAVA%" -cp "target\Shimeji-ee.jar" com.group_finity.mascot.assistant.Publisher publicar "%PACKAGE%" "%~1"
if errorlevel 1 exit /b 1
"%JAVA%" -cp "target\Shimeji-ee.jar" com.group_finity.mascot.assistant.Publisher instalador "target\Aizen.exe"
