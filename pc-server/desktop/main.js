const { app, BrowserWindow, ipcMain, clipboard } = require("electron");
const { spawn } = require("child_process");
const path = require("path");
const fs = require("fs");
const QRCode = require("qrcode");
const http = require("http");
let win, serverProc, tunnelProc, tunnelUrl = "", serverReady = false;
const root = path.join(__dirname, "..");
function sendState(message) { if (win && !win.isDestroyed()) win.webContents.send("state", { message, tunnelUrl, serverReady }); }
function startServer() {
  const node = process.execPath;
  const serverPath = path.join(root, "server.js");
  // app.asar is a virtual archive, not a real working directory on Windows.
  // Use the physical resources directory as cwd in packaged builds.
  const serverCwd = app.isPackaged ? process.resourcesPath : root;
  serverProc = spawn(node, [serverPath], { cwd: serverCwd, windowsHide: true, env: { ...process.env, ELECTRON_RUN_AS_NODE: "1" } });
  serverProc.on("error", e => {
    serverReady = false;
    sendState("Не удалось запустить локальный сервер: " + e.message);
  });
  serverProc.stdout.on("data", d => { const s=d.toString(); if(s.includes("запущен")) {serverReady=true;sendState("Локальный сервер запущен");} });
  serverProc.stderr.on("data", d => sendState(d.toString().trim()));
  serverProc.on("exit", c => {serverReady=false;sendState("Сервер остановлен ("+c+")");});
}
function startTunnel() {
  const bin = process.platform === "win32" ? "cloudflared.exe" : "cloudflared";
  tunnelProc = spawn(bin, ["tunnel","--protocol","http2","--url","http://localhost:8765"], { windowsHide:true });
  const consume = d => {
    const s=d.toString();
    const m=s.match(/https:\/\/[a-z0-9-]+\.trycloudflare\.com/i);
    if(m){tunnelUrl=m[0];sendState("Интернет-соединение готово");}
    if(/ERR|error/i.test(s)) sendState(s.trim().split("\n").slice(-1)[0]);
  };
  tunnelProc.stdout.on("data",consume); tunnelProc.stderr.on("data",consume);
  tunnelProc.on("error",e=>sendState("Не найден cloudflared. Установи его через winget: winget install Cloudflare.cloudflared"));
  tunnelProc.on("exit",c=>{tunnelUrl="";sendState("Cloudflare остановлен ("+c+")");});
}
function createWindow(){
 win=new BrowserWindow({width:1180,height:800,minWidth:900,minHeight:620,backgroundColor:"#0b1020",title:"VRBoxCamera Desktop",webPreferences:{preload:path.join(__dirname,"preload.js"),contextIsolation:true,nodeIntegration:false}});
 win.loadFile(path.join(__dirname,"index.html"));
 win.webContents.once("did-finish-load",()=>{sendState("Запускаем сервер…");startServer();setTimeout(startTunnel,1400);});
}
ipcMain.handle("copy-url",(_,v)=>{clipboard.writeText(String(v||""));return true;});
ipcMain.handle("make-qr",(_,v)=>QRCode.toDataURL(String(v||""),{width:180,margin:1}));
app.whenReady().then(createWindow);
app.on("window-all-closed",()=>{if(serverProc)serverProc.kill();if(tunnelProc)tunnelProc.kill();if(process.platform!=="darwin")app.quit();});
app.on("before-quit",()=>{if(serverProc)serverProc.kill();if(tunnelProc)tunnelProc.kill();});
