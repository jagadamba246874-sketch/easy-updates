const { contextBridge, ipcRenderer } = require('electron');
const N = {}; for (const n of ['start', 'pick', 'recent', 'save', 'folder', 'put', 'shown', 'opt', 'printers', 'address', 'probe', 'rawOpen', 'rawSend', 'rawClose', 'print', 'v', 'bar', 'toolOpen', 'toolBox', 'toolShow', 'toolClose', 'madeSave', 'madeOpen', 'toPdf', 'update', 'restart', 'ai', 'toolCtl', 'toolPic', 'menus', 'thumb', 'recentDo', 'dirty', 'closeNow', 'prefs', 'setup']) N[n] = (...a) => ipcRenderer.invoke(n, ...a);
N.made = f => ipcRenderer.on('made', (e, x) => f(x)); N.left = f => ipcRenderer.on('toolLeft', () => f());
N.closing = f => ipcRenderer.on('closing', () => f());
N.act = f => ipcRenderer.on('act', (e, x) => f(x));
N.said = f => ipcRenderer.on('said', (e, x) => f(x));
N.fresh = f => ipcRenderer.on('fresh', (e, x) => f(x));
N.files = f => ipcRenderer.on('files', (e, x) => f(x));
contextBridge.exposeInMainWorld('N', N);
