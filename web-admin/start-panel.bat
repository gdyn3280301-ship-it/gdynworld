@echo off
chcp 65001 >nul
cd /d "%~dp0"
echo [LordEra Web Admin] Starting panel...
node server.mjs
pause
