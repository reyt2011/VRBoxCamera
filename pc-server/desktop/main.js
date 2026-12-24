const { app, BrowserWindow, ipcMain, clipboard } = require("electron");
const { spawn } = require("child_process");
const path = require("path");
const QRCode = require("qrcode");
const http = require("http");

let win;
let serverProc;
let tunnelProc;
let tunnelUrl = "";
let serverReady = false;
let tunnelStarting = false;

const root = path.join(__dirname, "..");
const LOCAL_ORIGIN = "http://127.0.0.1:8765";

function sendState(message) {
  if (win && !win.isDestroyed()) {
    win.webContents.send("state", { message, tunnelUrl, serverReady });
  }
}

function probeServer() {
  return new Promise(resolve => {
    const req = http.get(LOCAL_ORIGIN + "/health", response => {
      let body = "";
      response.setEncoding("utf8");
      response.on("data", chunk => body += chunk);
      response.on("end", () => {
        try {
          const data = JSON.parse(body);
          resolve(response.statusCode === 200 && data.ok === true);
        } catch {
          resolve(false);
        }
      });
    });
    req.setTimeout(1800, () => req.destroy());
    req.on("error", () => resolve(false));
  });
}

async function waitForServer() {
  for (let attempt = 0; attempt < 40; attempt++) {
    if (!serverProc || serverProc.killed) return;
    if (await probeServer()) {
      serverReady = true;
      sendState("Локальный сервер проверен и отвечает");
      startTunnel();
      if (win && !win.isDestroyed()) {
        win.webContents.send("server-ready");
      }
      return;
    }
    await new Promise(resolve => setTimeout(resolve, 500));
  }
  serverReady = false;
  sendState("Локальный сервер не отвечает на /health. Проверь запуск сервера.");
}

function startServer() {
  const serverPath = path.join(root, "server.js");
  // In packaged builds the application files live in app.asar. Electron's
  // Node mode can execute that path; cwd must remain outside the archive.
  const serverCwd = app.isPackaged ? process.resourcesPath : root;

  serverProc = spawn(process.execPath, [serverPath], {
    cwd: serverCwd,
    windowsHide: true,
    env: { ...process.env, ELECTRON_RUN_AS_NODE: "1" },
    stdio: ["ignore", "pipe", "pipe"]
  });

  serverProc.on("error", error => {
    serverReady = false;
    sendState("Не удалось запустить локальный сервер: " + error.message);
  });
  serverProc.stdout.on("data", data => {
    const output = data.toString().trim();
    if (output) sendState(output.split("\n").slice(-1)[0]);
  });
  serverProc.stderr.on("data", data => {
    const output = data.toString().trim();
    if (output) sendState("Сервер: " + output.split("\n").slice(-1)[0]);
  });
  serverProc.on("exit", code => {
    serverReady = false;
    tunnelUrl = "";
    if (tunnelProc) {
      tunnelProc.kill();
      tunnelProc = null;
    }
    sendState("Локальный сервер остановлен (код " + code + ")");
  });

  waitForServer();
}

function startTunnel() {
  if (tunnelStarting || tunnelProc || !serverReady) return;
  tunnelStarting = true;
  sendState("Запускаем защищённый интернет-туннель…");

  const bin = process.platform === "win32" ? "cloudflared.exe" : "cloudflared";
  tunnelProc = spawn(bin, [
    "tunnel",
    "--no-autoupdate",
    "--protocol", "http2",
    "--url", LOCAL_ORIGIN
  ], { windowsHide: true, stdio: ["ignore", "pipe", "pipe"] });

  let outputBuffer = "";
  const consume = chunk => {
    outputBuffer += chunk.toString();
    const lines = outputBuffer.split(/\r?\n/);
    outputBuffer = lines.pop() || "";
    for (const line of lines) {
      const match = line.match(/https:\/\/[a-z0-9-]+\.trycloudflare\.com/i);
      if (match) {
        tunnelUrl = match[0];
        sendState("Туннель создан. Проверяем доступность адреса…");
      } else if (/failed to connect|unable to reach|connection refused|no such host|error/i.test(line)) {
        sendState("Cloudflare: " + line.trim().slice(-240));
      }
    }
  };

  tunnelProc.stdout.on("data", consume);
  tunnelProc.stderr.on("data", consume);
  tunnelProc.on("error", error => {
    tunnelStarting = false;
    tunnelProc = null;
    sendState("Не найден cloudflared. Установи Cloudflare Tunnel и перезапусти программу: " + error.message);
  });
  tunnelProc.on("exit", code => {
    tunnelStarting = false;
    tunnelProc = null;
    tunnelUrl = "";
    sendState("Cloudflare Tunnel завершился (код " + code + "). Перезапусти программу.");
  });
}

function createWindow() {
  win = new BrowserWindow({
    width: 1180,
    height: 800,
    minWidth: 900,
    minHeight: 620,
    backgroundColor: "#0b1020",
    title: "VRBoxCamera Desktop",
    webPreferences: {
      preload: path.join(__dirname, "preload.js"),
      contextIsolation: true,
      nodeIntegration: false
    }
  });

  win.loadFile(path.join(__dirname, "index.html"));
  win.webContents.once("did-finish-load", () => {
    sendState("Запускаем локальный сервер…");
    startServer();
  });
}

ipcMain.handle("copy-url", (_, value) => {
  clipboard.writeText(String(value || ""));
  return true;
});
ipcMain.handle("make-qr", (_, value) => {
  return QRCode.toDataURL(String(value || ""), { width: 180, margin: 1 });
});

app.whenReady().then(createWindow);

function stopChildren() {
  if (serverProc && !serverProc.killed) serverProc.kill();
  if (tunnelProc && !tunnelProc.killed) tunnelProc.kill();
}
app.on("window-all-closed", () => {
  stopChildren();
  if (process.platform !== "darwin") app.quit();
});
app.on("before-quit", stopChildren);
