const { app, BrowserWindow, ipcMain, clipboard } = require("electron");
const { spawn } = require("child_process");
const path = require("path");
const QRCode = require("qrcode");
const http = require("http");
const https = require("https");
const WebSocket = require("ws");

let win;
let serverProc;
let tunnelProc;
let tunnelUrl = "";
let serverReady = false;
let tunnelStarting = false;
let stopping = false;

const root = path.join(__dirname, "..");
const LOCAL_ORIGIN = "http://127.0.0.1:8765";

function sendState(message, verified = false) {
  if (win && !win.isDestroyed()) {
    win.webContents.send("state", { message, tunnelUrl: verified ? tunnelUrl : "", serverReady, tunnelVerified: verified });
  }
}
function sleep(ms) { return new Promise(resolve => setTimeout(resolve, ms)); }

function getJson(url, timeout = 5000) {
  return new Promise((resolve, reject) => {
    const req = https.get(url, { headers: { "Cache-Control": "no-cache" } }, res => {
      let body = "";
      res.setEncoding("utf8");
      res.on("data", chunk => body += chunk);
      res.on("end", () => {
        if (res.statusCode !== 200) return reject(new Error("HTTP " + res.statusCode));
        try { resolve(JSON.parse(body)); } catch { reject(new Error("Ответ не JSON")); }
      });
    });
    req.setTimeout(timeout, () => req.destroy(new Error("Таймаут HTTPS")));
    req.on("error", reject);
  });
}
function verifyWebSocket(baseUrl, timeout = 6000) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(baseUrl.replace(/^https:/, "wss:") + "/signal", {
      handshakeTimeout: timeout,
      perMessageDeflate: false
    });
    const timer = setTimeout(() => {
      try { ws.terminate(); } catch {}
      reject(new Error("Таймаут WebSocket handshake"));
    }, timeout + 500);
    ws.once("open", () => {
      clearTimeout(timer);
      ws.close(1000, "probe complete");
      resolve(true);
    });
    ws.once("unexpected-response", (_req, response) => {
      clearTimeout(timer);
      reject(new Error("WebSocket HTTP " + response.statusCode));
    });
    ws.once("error", error => {
      clearTimeout(timer);
      reject(error);
    });
  });
}
async function verifyPublicTunnel(candidate) {
  const health = await getJson(candidate + "/health");
  if (health.ok !== true || health.service !== "vrboxcamera") throw new Error("Публичный /health ответил неожиданными данными");
  await verifyWebSocket(candidate);
  return true;
}
function probeServer() {
  return new Promise(resolve => {
    const req = http.get(LOCAL_ORIGIN + "/health", response => {
      let body = "";
      response.setEncoding("utf8");
      response.on("data", chunk => body += chunk);
      response.on("end", () => {
        try { resolve(response.statusCode === 200 && JSON.parse(body).ok === true); }
        catch { resolve(false); }
      });
    });
    req.setTimeout(1800, () => req.destroy());
    req.on("error", () => resolve(false));
  });
}
async function waitForServer() {
  for (let attempt = 0; attempt < 40; attempt++) {
    if (stopping || !serverProc || serverProc.exitCode !== null) return;
    if (await probeServer()) {
      serverReady = true;
      sendState("Локальный сервер отвечает. Запускаем Cloudflare…");
      startTunnel();
      if (win && !win.isDestroyed()) win.webContents.send("server-ready");
      return;
    }
    await sleep(500);
  }
  serverReady = false;
  sendState("Локальный сервер не отвечает на /health. Туннель не запускался.");
}
function startServer() {
  const serverPath = path.join(root, "server.js");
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
    const line = data.toString().trim();
    if (line) sendState("Сервер: " + line.split("\n").slice(-1)[0]);
  });
  serverProc.stderr.on("data", data => {
    const line = data.toString().trim();
    if (line) sendState("Сервер: " + line.split("\n").slice(-1)[0]);
  });
  serverProc.on("exit", code => {
    serverReady = false;
    tunnelUrl = "";
    if (tunnelProc && !tunnelProc.killed) tunnelProc.kill();
    tunnelProc = null;
    tunnelStarting = false;
    sendState("Локальный сервер завершился (код " + code + "). Интернет-ссылка отключена.");
  });
  waitForServer();
}
function startTunnel() {
  if (tunnelStarting || tunnelProc || !serverReady || stopping) return;
  tunnelStarting = true;
  tunnelUrl = "";
  sendState("Запускаем Cloudflare Tunnel (автовыбор протокола)…");
  const bin = process.platform === "win32" ? "cloudflared.exe" : "cloudflared";
  tunnelProc = spawn(bin, [
    "tunnel", "--no-autoupdate", "--protocol", "auto",
    "--url", LOCAL_ORIGIN, "--loglevel", "info"
  ], { windowsHide: true, stdio: ["ignore", "pipe", "pipe"] });

  let buffer = "";
  const consume = chunk => {
    buffer += chunk.toString();
    const lines = buffer.split(/\r?\n/);
    buffer = lines.pop() || "";
    for (const raw of lines) {
      const line = raw.trim();
      const match = line.match(/https:\/\/[a-z0-9-]+\.trycloudflare\.com/i);
      if (match) {
        const candidate = match[0];
        if (!tunnelUrl) {
          tunnelUrl = candidate;
          sendState("Адрес Cloudflare получен. Проверяем HTTPS и WebSocket…");
          verifyPublicTunnel(candidate).then(() => {
            if (tunnelProc && !stopping && tunnelUrl === candidate) {
              tunnelStarting = false;
              sendState("Интернет-туннель и WebSocket проверены. Можно подключать телефон.", true);
            }
          }).catch(async error => {
            if (!tunnelProc || stopping || tunnelUrl !== candidate) return;
            sendState("Cloudflare адрес пока не готов: " + error.message + ". Повторная проверка…");
            // A quick tunnel may publish its hostname before its edge route is active.
            for (let i = 0; i < 12 && tunnelProc && !stopping && tunnelUrl === candidate; i++) {
              await sleep(2500);
              try {
                await verifyPublicTunnel(candidate);
                if (tunnelProc && !stopping && tunnelUrl === candidate) {
                  tunnelStarting = false;
                  sendState("Интернет-туннель и WebSocket проверены. Можно подключать телефон.", true);
                }
                return;
              } catch (retryError) {
                sendState("Проверка Cloudflare (" + (i + 1) + "/12): " + retryError.message);
              }
            }
            if (tunnelProc && !stopping && tunnelUrl === candidate) {
              tunnelUrl = "";
              tunnelStarting = false;
              sendState("Cloudflare выдал адрес, но HTTPS/WebSocket через него недоступны. Ссылка не будет показана как готовая. Проверь сеть/Cloudflare и перезапусти Desktop.");
            }
          });
        }
      } else if (line && !/context canceled|shutting down control stream/i.test(line)) {
        sendState("Cloudflare: " + line.slice(-220));
      }
    }
  };
  tunnelProc.stdout.on("data", consume);
  tunnelProc.stderr.on("data", consume);
  tunnelProc.on("error", error => {
    tunnelStarting = false;
    tunnelProc = null;
    sendState("Не удалось запустить cloudflared: " + error.message + ". Проверь установку Cloudflare Tunnel.");
  });
  tunnelProc.on("exit", code => {
    tunnelStarting = false;
    tunnelProc = null;
    tunnelUrl = "";
    if (!stopping) sendState("Cloudflare Tunnel завершился (код " + code + "). Ссылка недействительна.");
  });
}
function createWindow() {
  win = new BrowserWindow({
    width: 1180, height: 800, minWidth: 900, minHeight: 620,
    backgroundColor: "#0b1020", title: "VRBoxCamera Desktop",
    webPreferences: { preload: path.join(__dirname, "preload.js"), contextIsolation: true, nodeIntegration: false }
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
ipcMain.handle("make-qr", (_, value) => QRCode.toDataURL(String(value || ""), { width: 180, margin: 1 }));
app.whenReady().then(createWindow);
function stopChildren() {
  stopping = true;
  if (serverProc && !serverProc.killed) serverProc.kill();
  if (tunnelProc && !tunnelProc.killed) tunnelProc.kill();
}
app.on("window-all-closed", () => {
  stopChildren();
  if (process.platform !== "darwin") app.quit();
});
app.on("before-quit", stopChildren);
