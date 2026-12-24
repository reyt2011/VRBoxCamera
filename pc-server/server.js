const http = require("http");
const fs = require("fs");
const path = require("path");
const { WebSocketServer } = require("ws");

const PORT = Number(process.env.PORT || 8765);
const ROOT = path.join(__dirname, "public");
const rooms = new Map();

const server = http.createServer((req, res) => {
  const pathname = new URL(req.url, "http://localhost").pathname;

  // A real health endpoint lets the desktop app wait for the origin before
  // creating the public tunnel. It also makes tunnel diagnostics unambiguous.
  if (pathname === "/health") {
    res.writeHead(200, {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store"
    });
    return res.end(JSON.stringify({ ok: true, service: "vrboxcamera", websocket: "/signal" }));
  }

  const file = pathname === "/" ? "index.html" : pathname.replace(/^\/+/, "");
  const full = path.resolve(ROOT, file);
  if (!full.startsWith(ROOT + path.sep) && full !== path.join(ROOT, "index.html")) {
    res.writeHead(403);
    return res.end("Forbidden");
  }

  fs.readFile(full, (err, data) => {
    if (err) {
      res.writeHead(404, { "Cache-Control": "no-store" });
      return res.end("Not found");
    }
    const ext = path.extname(full);
    const type = ext === ".html" ? "text/html; charset=utf-8" :
      ext === ".js" ? "text/javascript; charset=utf-8" :
      ext === ".css" ? "text/css; charset=utf-8" : "application/octet-stream";
    res.writeHead(200, { "Content-Type": type, "Cache-Control": "no-store" });
    res.end(data);
  });
});

const wss = new WebSocketServer({ noServer: true, maxPayload: 1024 * 1024 });

server.on("upgrade", (req, socket, head) => {
  const pathname = new URL(req.url, "http://localhost").pathname;
  console.log("[WS] upgrade", req.method, pathname, "host=" + (req.headers.host || "unknown"));
  if (pathname !== "/signal" || req.headers.upgrade?.toLowerCase() !== "websocket") {
    socket.write("HTTP/1.1 404 Not Found\r\nConnection: close\r\n\r\n");
    socket.destroy();
    return;
  }
  wss.handleUpgrade(req, socket, head, ws => wss.emit("connection", ws, req));
});

function send(ws, data) {
  if (ws && ws.readyState === 1) ws.send(JSON.stringify(data));
}

wss.on("connection", ws => {
  ws.room = null;
  ws.role = null;
  console.log("[WS] connected");

  ws.on("message", raw => {
    let msg;
    try {
      msg = JSON.parse(raw.toString());
    } catch {
      return send(ws, { type: "error", message: "Некорректное сообщение" });
    }

    if (msg.type === "join") {
      const room = String(msg.room || "").replace(/[^a-zA-Z0-9_-]/g, "").slice(0, 32);
      const role = msg.role === "publisher" ? "publisher" :
        msg.role === "viewer" ? "viewer" : null;
      if (!room || !role) return send(ws, { type: "error", message: "Некорректная комната" });

      // A socket may reconnect/rejoin; release its previous slot first.
      if (ws.room && ws.role) {
        const previous = rooms.get(ws.room);
        if (previous && previous[ws.role] === ws) {
          previous[ws.role] = null;
          if (!previous.publisher && !previous.viewer) rooms.delete(ws.room);
        }
      }

      let entry = rooms.get(room);
      if (!entry) {
        entry = { publisher: null, viewer: null };
        rooms.set(room, entry);
      }
      if (entry[role] && entry[role] !== ws && entry[role].readyState === 1) {
        return send(ws, { type: "error", message: "Эта роль уже подключена" });
      }

      ws.room = room;
      ws.role = role;
      entry[role] = ws;
      console.log("[ROOM]", room, role, "joined");
      send(ws, { type: "joined", role });
      if (entry.publisher && entry.viewer) {
        send(entry.publisher, { type: "ready" });
        send(entry.viewer, { type: "ready" });
      }
      return;
    }

    if (!ws.room || !ws.role) return;
    const entry = rooms.get(ws.room);
    if (!entry) return;
    const peer = entry[ws.role === "publisher" ? "viewer" : "publisher"];
    if (["offer", "answer", "candidate", "bye"].includes(msg.type)) send(peer, msg);
  });

  ws.on("close", () => {
    console.log("[WS] disconnected", ws.room || "-", ws.role || "-");
    if (!ws.room || !ws.role) return;
    const entry = rooms.get(ws.room);
    if (!entry) return;
    if (entry[ws.role] === ws) entry[ws.role] = null;
    send(entry[ws.role === "publisher" ? "viewer" : "publisher"], { type: "peer-left" });
    if (!entry.publisher && !entry.viewer) rooms.delete(ws.room);
  });

  ws.on("error", err => console.error("[WS] socket error:", err.message));
});

server.on("error", err => {
  console.error("[HTTP] server error:", err);
  process.exitCode = 1;
});

server.listen(PORT, "0.0.0.0", () => {
  console.log("VRBoxCamera PC server запущен");
  console.log("Просмотр на этом ПК: http://127.0.0.1:" + PORT);
  console.log("Проверка: http://127.0.0.1:" + PORT + "/health");
  console.log("Сигнализация: ws://127.0.0.1:" + PORT + "/signal");
});
