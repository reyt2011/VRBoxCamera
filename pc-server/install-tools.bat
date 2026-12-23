@echo off
chcp 65001 >nul
echo Устанавливаю Node.js LTS и Cloudflare Tunnel через winget...
where winget >nul 2>nul
if errorlevel 1 (
  echo winget не найден. Установи "Установщик приложений" из Microsoft Store.
  pause
  exit /b 1
)
winget install --id OpenJS.NodeJS.LTS -e --accept-package-agreements --accept-source-agreements
winget install --id Cloudflare.cloudflared -e --accept-package-agreements --accept-source-agreements
echo.
echo Установка завершена. Закрой это окно, открой новое и запусти start-server.bat.
pause
