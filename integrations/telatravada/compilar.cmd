@echo off
rem Makes AizenTelaTravada.exe (remote screen while Windows is locked) with the C# compiler that comes
rem with Windows. Called by build.cmd:  compilar.cmd <output folder>
setlocal
cd /d "%~dp0"
set "CSC=%SystemRoot%\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
if not exist "%CSC%" exit /b 1
if not exist "%~1" mkdir "%~1"
"%CSC%" /nologo /target:winexe /platform:x64 /optimize+ /codepage:65001 /win32manifest:app.manifest /win32icon:..\..\img\icon.ico ^
  /r:System.ServiceProcess.dll /r:System.Core.dll /out:"%~1\AizenTelaTravada.exe" AizenTelaTravada.cs
