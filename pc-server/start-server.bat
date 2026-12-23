@echo off
chcp 65001 >nul
cd /d "%~dp0"
where node >nul 2>nul
if errorlevel 1 (
  echo Не найден Node.js. Установи Node.js LTS, затем запусти этот файл снова.
  pause
  exit /b 1
)
where cloudflared >nul 2>nul
if errorlevel 1 (
  echo Не найден cloudflared. Установи Cloudflare cloudflared, затем запусти снова.
  pause
  exit /b 1
)
if not exist node_modules (
  echo Устанавливаю зависимости сервера...
  call npm install
  if errorlevel 1 pause & exit /b 1
)
start "VRBoxCamera Server" cmd /k "cd /d ""%~dp0"" && npm start"
timeout /t 2 >nul
echo.
echo Сейчас появится публичный HTTPS-адрес. Вставь его в VRBoxCamera на телефоне.
echo Страница просмотра на этом ПК: http://localhost:8765
echo.
cloudflared tunnel --url http://localhost:8765
pause
