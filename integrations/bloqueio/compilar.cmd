@echo off
rem Makes AizenBloqueio.exe (the Aizen on the Windows lock screen) with the C# compiler that comes
rem with Windows. Called by build.cmd:  compilar.cmd <output folder>
setlocal enabledelayedexpansion
cd /d "%~dp0"
set "CSC=%SystemRoot%\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
if not exist "%CSC%" exit /b 1
if not exist "%~1" mkdir "%~1"
set "PICTURES="
for %%P in (1 2 3 4 5a 7 8 9 10 11 11b 11c 18 19 20 21 22) do set "PICTURES=!PICTURES! /res:..\..\img\Aizen\shime%%P.png,shime%%P.png"
"%CSC%" /nologo /target:winexe /platform:x64 /optimize+ /codepage:65001 /win32manifest:app.manifest /win32icon:..\..\img\icon.ico ^
  /r:System.ServiceProcess.dll %PICTURES% /out:"%~1\AizenBloqueio.exe" AizenBloqueio.cs
