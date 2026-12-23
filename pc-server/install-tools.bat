@echo off
setlocal
title VRBoxCamera - Install tools
echo Installing Node.js LTS and Cloudflare Tunnel...
where winget >nul 2>nul
if errorlevel 1 (
  echo ERROR: winget was not found.
  echo Install "App Installer" from Microsoft Store, then run this file again.
  pause
  exit /b 1
)
winget install --id OpenJS.NodeJS.LTS --exact --silent --accept-package-agreements --accept-source-agreements
if errorlevel 1 (
  echo Node.js installation reported an error. Check winget output above.
  pause
  exit /b 1
)
winget install --id Cloudflare.cloudflared --exact --silent --accept-package-agreements --accept-source-agreements
if errorlevel 1 (
  echo cloudflared installation reported an error. Check winget output above.
  pause
  exit /b 1
)
echo.
echo Installation finished.
echo CLOSE this window, open a NEW Command Prompt, then run start-server.bat.
pause
