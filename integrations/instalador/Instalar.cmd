@echo off
rem Instala o Shimeji-ee para este usuario do Windows: copia para %LOCALAPPDATA%\Shimeji-ee,
rem cria atalhos no Menu Iniciar e na Inicializacao (abre sozinho com o Windows) e abre.
rem Nao precisa de Java: ele vem junto (pasta runtime). Rodar de novo atualiza e mantem as
rem configuracoes.
setlocal
cd /d "%~dp0"
set "INSTALL=%LOCALAPPDATA%\Shimeji-ee"
set "INTERACTIVE=1"

rem Dentro do Aizen.exe (um arquivo so) os arquivos vem num Shimeji-ee.zip: abre ele primeiro
if exist "Shimeji-ee.zip" (
  set "INTERACTIVE="
  echo Preparando os arquivos...
  if exist "%TEMP%\aizen-instalacao" rmdir /s /q "%TEMP%\aizen-instalacao"
  powershell -NoProfile -Command "Expand-Archive -LiteralPath 'Shimeji-ee.zip' -DestinationPath '%TEMP%\aizen-instalacao'"
  cd /d "%TEMP%\aizen-instalacao"
)

if not exist "Shimeji-ee\Shimeji-ee.exe" (
  echo Extraia o zip inteiro antes de rodar o Instalar.cmd.
  pause
  exit /b 1
)

rem Fecha o Shimeji-ee, se estiver aberto, para atualizar
powershell -NoProfile -Command "Get-CimInstance Win32_Process -Filter \"Name='javaw.exe' OR Name='java.exe'\" | Where-Object { $_.CommandLine -like '*Shimeji-ee.jar*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force }; Start-Sleep -Seconds 2"

echo Instalando em %INSTALL% ...
if exist "%INSTALL%\conf\settings.properties" (
  robocopy "Shimeji-ee" "%INSTALL%" /E /NFL /NDL /NJH /NJS /NP /XF settings.properties *.log *.lck >nul
) else (
  robocopy "Shimeji-ee" "%INSTALL%" /E /NFL /NDL /NJH /NJS /NP /XF *.log *.lck >nul
)
if errorlevel 8 (
  echo Nao consegui copiar os arquivos para %INSTALL%.
  pause
  exit /b 1
)

powershell -NoProfile -Command ^
  "$s = New-Object -ComObject WScript.Shell;" ^
  "foreach ($f in @([Environment]::GetFolderPath('Programs'), [Environment]::GetFolderPath('Startup'))) {" ^
  "  $l = $s.CreateShortcut((Join-Path $f 'Shimeji-ee.lnk'));" ^
  "  $l.TargetPath = '%INSTALL%\Shimeji-ee.exe'; $l.WorkingDirectory = '%INSTALL%';" ^
  "  $l.IconLocation = '%INSTALL%\Shimeji-ee.exe,0'; $l.Description = 'Shimeji-ee'; $l.Save() }"

start "" "%INSTALL%\Shimeji-ee.exe"
echo.
echo Pronto! O Shimeji abriu e vai abrir sozinho quando o Windows iniciar.
echo Tambem esta no Menu Iniciar. As configuracoes ficam em %USERPROFILE%\.shimeji-notify
if exist "%TEMP%\aizen-instalacao" (
  cd /d "%TEMP%"
  rmdir /s /q "%TEMP%\aizen-instalacao"
)
if defined INTERACTIVE (
  pause
) else (
  timeout /t 6 >nul
)
