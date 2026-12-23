const { contextBridge, ipcRenderer } = require("electron");
contextBridge.exposeInMainWorld("vrbox", {
  onState: (callback) => ipcRenderer.on("state", (_, state) => callback(state)),
  copy: (value) => ipcRenderer.invoke("copy-url", value),
  makeQr: (value) => ipcRenderer.invoke("make-qr", value)
});
