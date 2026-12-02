@echo off
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\BartzGameServer.ps1" -Action Start
exit /b %errorlevel%
