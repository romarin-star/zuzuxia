@echo off
setlocal
rem Use PowerShell 7 when available: Windows PowerShell 5.1 mangles non-ASCII
rem paths (e.g. Chinese folder names) when passing arguments to child processes.
set "PS=powershell.exe"
if exist "%ProgramFiles%\PowerShell\7\pwsh.exe" set "PS=%ProgramFiles%\PowerShell\7\pwsh.exe"
"%PS%" -NoProfile -ExecutionPolicy Bypass -File "%~dp0start-demo.ps1" %*
if errorlevel 1 pause
