@echo off
setlocal
title VRBoxCamera PC Server
cd /d "%~dp0"
where node >nul 2>nul
if errorlevel 1 (
  echo ERROR: Node.js not found. Run install-tools.bat, then reopen Command Prompt.
  pause
  exit /b 1
)
where cloudflared >nul 2>nul
if errorlevel 1 (
  echo ERROR: cloudflared not found. Run install-tools.bat, then reopen Command Prompt.
  pause
  exit /b 1
)
if not exist node_modules (
  echo Installing server dependencies...
  call npm install
  if errorlevel 1 (
    echo npm install failed.
    pause
    exit /b 1
  )
)
start "VRBoxCamera Server" cmd /k "cd /d ""%~dp0"" && npm start"
timeout /t 2 >nul
echo.
echo Starting Cloudflare Tunnel...
echo Copy the HTTPS URL shown below into VRBoxCamera on your phone.
echo Keep this window open while streaming.
echo Local viewer page: http://localhost:8765
echo.
cloudflared tunnel --url http://localhost:8765
pause
