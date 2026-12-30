'use strict';
const { app, BrowserWindow, ipcMain, dialog, protocol, net: enet, safeStorage, shell, Menu, nativeTheme, session, WebContentsView } = require('electron');
const path = require('path'), fs = require('fs'), os = require('os'), net = require('net'), { execFile } = require('child_process'), { pathToFileURL } = require('url');
const Up = require('./update'), VER = global.easyVersion || app.getVersion(); let fresh = '';
const Ai = require('./ai'); let ai;
const Vault = require('./vault'), WIN = process.platform === 'win32', MAC = process.platform === 'darwin' || !app.isPackaged && !!process.env.EASY_MAC;
let win, vault, ready = false, queue = [];
protocol.registerSchemesAsPrivileged([{ scheme: 'app', privileges: { standard: true, secure: true, supportFetchAPI: true, codeCache: true, stream: true } }]);
app.commandLine.appendSwitch('disable-component-update'); app.commandLine.appendSwitch('disable-background-networking');
if (!app.requestSingleInstanceLock()) app.quit();

// ---- settings
const file = n => path.join(app.getPath('userData'), n);
const readJson = (n, d) => { try { return JSON.parse(fs.readFileSync(file(n), 'utf8')); } catch { return d; } };
function write(n, data) { const t = file(n + '.tmp'); fs.writeFileSync(t, data, { mode: 0o600 }); fs.renameSync(t, file(n)); }
let set = { host: '', port: 9100, recent: [], opt: null, bar: null };

// ---- files
const KIND = /\.(pdf|jpe?g|png|webp|bmp|heic|heif|xlsx|xlsm|xls|csv|ods|docx?|odt|rtf|pptx?|odp|txt)$/i;
const rid = p => require('crypto').createHash('sha1').update(p).digest('hex'), pic = id => path.join(app.getPath('userData'), 'recents', id + '.jpg');
/* Recents, newest first, without files that are gone */
function recents() { set.recent = set.recent.filter(p => { if (fs.existsSync(p)) return true; fs.rm(pic(rid(p)), { force: true }, () => { }); return false; }); return set.recent.map(p => { const id = rid(p); let t = ''; try { t = 'data:image/jpeg;base64,' + fs.readFileSync(pic(id)).toString('base64'); } catch { /* none yet */ } return { id, name: path.basename(p), when: (set.when || {})[id] || 0, thumb: t }; }); }
async function load(paths) {
  const out = [];
  for (const p of paths.filter(p => KIND.test(p))) {
    try { const st = await fs.promises.stat(p); if (!st.isFile() || st.size > 1.5e9) continue; out.push({ id: rid(p), name: path.basename(p), data: await fs.promises.readFile(p) }); set.recent = [p, ...set.recent.filter(x => x !== p)].slice(0, 24); set.when = { ...set.when, [rid(p)]: Date.now() }; } catch { /* gone */ }
  }
  if (out.length) write('settings.json', JSON.stringify(set));
  return out;
}
const fromArgs = a => a.slice(1).filter(x => !x.startsWith('-') && KIND.test(x)).map(x => path.resolve(x));
async function push(paths) { if (!paths.length) return; if (!ready) { queue.push(...paths); return; } const f = await load(paths); if (f.length) win.webContents.send('files', f); if (win.isMinimized()) win.restore(); win.focus(); }
app.on('open-file', (e, p) => { e.preventDefault(); push([p]); });
app.on('second-instance', (e, argv, cwd) => push(argv.slice(1).filter(x => !x.startsWith('-') && KIND.test(x)).map(x => path.resolve(cwd, x))));

// ---- window
function create() {
  win = new BrowserWindow({ width: 1280, height: 820, minWidth: 980, minHeight: 640, show: false, backgroundColor: '#f4f5f7', title: 'Easy Print', titleBarStyle: 'hidden',
    ...(MAC ? { trafficLightPosition: { x: 16, y: 15 } } : { titleBarOverlay: { color: '#dcdfe6', symbolColor: '#5b5e66', height: 43 } }),
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, sandbox: true, nodeIntegration: false, spellcheck: false } });
  win.loadURL('app://ui/index.html'); win.once('ready-to-show', () => win.show());
  win.webContents.setWindowOpenHandler(() => ({ action: 'deny' })); win.webContents.on('will-navigate', e => e.preventDefault());
  win.webContents.session.setPermissionRequestHandler((w, p, cb) => cb(false));
  let asked = 0; win.on('close', e => { if (sure || !unsaved || !ready || Date.now() - asked < 1500 && win.webContents.isCrashed()) return; e.preventDefault(); asked = Date.now(); win.show(); win.webContents.send('closing'); }); win.on('blur', () => { }); win.on('closed', () => { for (const [, t] of tvs) try { t.v.webContents.close(); } catch { } tvs.clear(); ready = false; win = null; sure = false; unsaved = 0; });
}
app.whenReady().then(() => {
  nativeTheme.themeSource = 'light'; Object.assign(set, readJson('settings.json', {}));
  const root = path.join(__dirname, 'ui');
  protocol.handle('app', r => { const u = new URL(r.url), p = path.normalize(path.join(root, decodeURIComponent(u.pathname))); if (u.host !== 'ui' || !p.startsWith(root + path.sep)) return new Response('', { status: 404 }); return enet.fetch(pathToFileURL(p).toString()); });
  vault = new Vault({     load: () => { if (!fs.existsSync(file('safe.bin'))) return null; return safeStorage.decryptString(fs.readFileSync(file('safe.bin'))); },
    save: s => { if (!safeStorage.isEncryptionAvailable()) throw new Error('safe'); write('safe.bin', safeStorage.encryptString(s)); } });
  ai = new Ai({ load: () => fs.existsSync(file('claude.bin')) ? safeStorage.decryptString(fs.readFileSync(file('claude.bin'))) : '', save: s => { if (!safeStorage.isEncryptionAvailable()) throw new Error('safe'); write('claude.bin', safeStorage.encryptString(s)); }, drop: () => fs.rmSync(file('claude.bin'), { force: true }) });
  Menu.setApplicationMenu(MAC ? Menu.buildFromTemplate([{ role: 'appMenu' }, { role: 'editMenu' }, { role: 'windowMenu' }]) : null);
  create(); push(fromArgs(process.argv).slice(app.isPackaged ? 0 : 0));
});
app.on('window-all-closed', () => { if (!MAC) app.quit(); }); app.on('activate', () => { if (!win) create(); });

const on = (n, f) => ipcMain.handle(n, (e, ...a) => { if (!win || e.senderFrame !== win.webContents.mainFrame) throw new Error('no'); return f(...a); });
on('start', async () => { ready = true; Up.started(); if (!look.t) { setTimeout(() => look().catch(() => { }), 4000); look.t = setInterval(() => look().catch(() => { }), 36e5 * 4); } const q = queue.splice(0); if (q.length) setTimeout(() => push(q), 0); return { mac: MAC, version: VER, fresh, host: set.host, port: set.port, opt: set.opt, bar: set.bar, recent: recents(), saved: vault.size, code: vault.hasCode }; });
on('pick', async o => { const r = await dialog.showOpenDialog(win, { properties: ['openFile', 'multiSelections'], filters: o == 'photo' ? [{ name: 'Photos', extensions: ['jpg', 'jpeg', 'png', 'webp', 'bmp'] }] : [{ name: 'All files', extensions: ['pdf', 'jpg', 'jpeg', 'png', 'webp', 'bmp', 'heic', 'heif', 'xlsx', 'xlsm', 'xls', 'csv', 'ods', 'docx', 'doc', 'odt', 'rtf', 'pptx', 'ppt', 'odp', 'txt'] }] }); return r.canceled ? [] : load(r.filePaths); });
const look = async () => { fresh = await Up.check(VER) || ''; if (fresh && win) win.webContents.send('fresh', fresh); return fresh; };
/* the app was first called Easy PDF: an updated old copy renames its Windows shortcuts */
const OLD = app.isPackaged ? /Easy PDF(\.exe)?$/.test(process.execPath) : !!process.env.EASY_OLD;
const rename = dirs => { for (const d of dirs) try { const a = path.join(d, 'Easy PDF.lnk'), b = path.join(d, 'Easy Print.lnk'); if (fs.existsSync(a) && !fs.existsSync(b)) fs.renameSync(a, b); } catch { /* not ours to change */ } };
if (OLD && (WIN || process.env.EASY_LINKS)) rename(WIN ? [app.getPath('desktop'), path.join(app.getPath('appData'), 'Microsoft', 'Windows', 'Start Menu', 'Programs')] : [process.env.EASY_LINKS]);
/* PDFs opened with this app get a document icon of their own. A new file name for each drawing makes Windows forget the old one */
async function docIcon() {
  if (!app.isPackaged) return; const run = (f, a) => new Promise(ok => execFile(f, a, { windowsHide: true, timeout: 20000 }, () => ok())), icon = fs.readFileSync(path.join(__dirname, 'ui/pdf.ico')), id = require('crypto').createHash('sha1').update(icon).digest('hex').slice(0, 8);
  if (MAC) { if (set.docIcon == id + VER) return; await run('/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister', ['-f', path.resolve(process.execPath, '../../..')]); }
  else if (WIN) {
    const f = path.join(app.getPath('userData'), 'pdf-' + id + '.ico'); if (set.docIcon == id + VER && fs.existsSync(f)) return; fs.writeFileSync(f, icon);
    for (const k of ['EasyPDF.File', 'Applications\\' + path.basename(process.execPath)]) await run('reg', ['add', 'HKCU\\Software\\Classes\\' + k + '\\DefaultIcon', '/ve', '/t', 'REG_SZ', '/d', '"' + f + '",0', '/f']);
    await run('ie4uinit.exe', ['-show']); await run('ie4uinit.exe', ['-ClearIconCache']);
  } else return;
  set.docIcon = id + VER; write('settings.json', JSON.stringify(set));
}
setTimeout(() => docIcon().catch(() => { }), 4000);
on('update', look); on('restart', () => { app.relaunch(); app.quit(); });
on('recent', id => { const p = set.recent.find(p => rid(p) === id); return p ? load([p]) : []; });
on('thumb', (id, b) => { if (!/^[0-9a-f]{40}$/.test(id) || b.length > 4e5) return; fs.mkdirSync(path.dirname(pic(id)), { recursive: true }); fs.writeFileSync(pic(id), Buffer.from(b), { mode: 0o600 }); });
on('recentDo', async (id, what, name) => {
  if (what === 'clear') { set.recent = []; set.when = {}; fs.rmSync(path.dirname(pic('x')), { recursive: true, force: true }); app.clearRecentDocuments(); return void write('settings.json', JSON.stringify(set)); }
  const p = set.recent.find(p => rid(p) === id); if (!p) return 'File not found'; const keep = () => write('settings.json', JSON.stringify(set));
  if (what === 'show') return void shell.showItemInFolder(p); if (what === 'forget') { set.recent = set.recent.filter(x => x !== p); fs.rmSync(pic(id), { force: true }); return void keep(); } if (what !== 'name') return;
  const n = String(name).replace(/[\\/:*?"<>|\x00-\x1f]/g, ' ').trim().replace(/[. ]+$/, ''); if (!n) return 'Choose another name'; const q = path.join(path.dirname(p), n + path.extname(p)); if (q === p) return; if (fs.existsSync(q) && q.toLowerCase() !== p.toLowerCase()) return 'That name is already used';
  try { await fs.promises.rename(p, q); } catch { return 'Couldn’t rename. Close the file in other apps'; } set.recent = set.recent.map(x => x === p ? q : x); set.when = { ...set.when, [rid(q)]: (set.when || {})[id] }; try { fs.renameSync(pic(id), pic(rid(q))); } catch { /* none */ } keep();
});
let unsaved = 0, sure = false; on('dirty', n => { unsaved = n | 0; }); on('closeNow', () => { sure = true; win.close(); });
/* the system's own window for this printer */
on('prefs', async name => { if (!(await win.webContents.getPrintersAsync()).some(p => p.name === name)) return 'Printer not found'; if (WIN) { execFile('rundll32.exe', ['printui.dll,PrintUIEntry', '/e', '/n', name], { windowsHide: false }, () => { }); return ''; } if (process.platform === 'darwin') { await shell.openExternal('x-apple.systempreferences:com.apple.Print-Scan-Settings.extension').catch(() => shell.openExternal('x-apple.systempreferences:com.apple.preference.printfax')); return ''; } return 'Not available here'; });
on('save', async (name, data) => { const r = await dialog.showSaveDialog(win, { defaultPath: name }); if (r.canceled) return ''; await fs.promises.writeFile(r.filePath, Buffer.from(data)); return path.basename(r.filePath); });
let folder = null;
on('folder', async () => { const r = await dialog.showOpenDialog(win, { properties: ['openDirectory', 'createDirectory'] }); folder = r.canceled ? null : r.filePaths[0]; return !!folder; });
on('put', async (name, data) => { if (!folder) return; await fs.promises.writeFile(path.join(folder, path.basename(name)), Buffer.from(data)); });
on('shown', () => { if (folder) shell.openPath(folder); });
on('bar', b => { set.bar = b; write('settings.json', JSON.stringify(set)); });
on('opt', o => { set.opt = o; write('settings.json', JSON.stringify(set)); });

// ---- printers
on('printers', async () => (await win.webContents.getPrintersAsync()).map(p => ({ name: p.name, title: p.displayName || p.name, main: !!p.isDefault })));
on('address', (h, p) => { if (!/^[A-Za-z0-9.\-]{0,80}$/.test(h) || !(p > 0 && p < 65536)) return false; set.host = h; set.port = p; write('settings.json', JSON.stringify(set)); return true; });
const dial = ms => new Promise((ok, no) => { const s = net.connect({ host: set.host, port: set.port }); const t = setTimeout(() => { s.destroy(); no(new Error('wifi')); }, ms); s.once('connect', () => { clearTimeout(t); ok(s); }); s.once('error', () => { clearTimeout(t); no(new Error('wifi')); }); });
let line = null;
/* the printer's own name, asked over the same port it prints on */
let ident = {};
on('probe', async () => {
  if (!set.host) return null; if (line) return { ok: true, name: ident[set.host] || '' };
  try {
    const s = await dial(2500), k = set.host; if (ident[k] !== undefined) { s.destroy(); return { ok: true, name: ident[k] }; }
    const name = await new Promise(ok => { let b = ''; const end = () => { clearTimeout(t); ok(((/@PJL INFO ID\s+"?([^"\r\n\f]+)/i.exec(b) || [])[1] || '').trim()); }, t = setTimeout(end, 1500); s.on('data', d => { b += d.toString('latin1'); if (/INFO ID\s+"?[^\r\n]+[\r\n]/i.test(b)) end(); }); s.on('close', end); s.on('error', end); s.write('\x1b%-12345X@PJL\r\n@PJL INFO ID\r\n\x1b%-12345X'); }); s.destroy(); ident[k] = name; return { ok: true, name };
  } catch { return { ok: false, name: ident[set.host] || '' }; }
});
on('rawOpen', async () => { if (line) throw new Error('busy'); const s = await dial(6000); s.setNoDelay(true); s.bad = false; s.on('error', () => { s.bad = true; }); s.on('close', () => { s.bad = true; }); s.resume(); line = s; });
on('rawSend', b => new Promise((ok, no) => { const s = line; if (!s || s.bad) return no(new Error('lost')); const end = () => no(new Error('lost')); s.once('close', end); s.write(Buffer.from(b), e => { s.off('close', end); e ? no(new Error('lost')) : ok(); }); }));
on('rawClose', kill => new Promise(ok => { const s = line; line = null; if (!s) return ok(); if (kill || s.bad) { s.destroy(); return ok(); } const t = setTimeout(() => { s.destroy(); ok(); }, 4000); s.once('close', () => { clearTimeout(t); ok(); }); s.end(); }));
on('print', async (name, o, data) => {
  const known = (await win.webContents.getPrintersAsync()).some(p => p.name === name); if (!known) throw new Error('printer');
  const n = Math.max(1, Math.min(99, o.copies | 0)), paper = ['A4', 'A5', 'Legal'].includes(o.paper) ? o.paper : 'A4';
  const f = path.join(os.tmpdir(), 'easypdf-' + require('crypto').randomUUID() + '.pdf'); await fs.promises.writeFile(f, Buffer.from(data), { mode: 0o600 });
  const exe = WIN ? path.join(app.isPackaged ? process.resourcesPath : path.join(__dirname, 'res'), 'SumatraPDF.exe') : 'lp';
  const args = WIN ? ['-print-to', name, '-silent', '-exit-when-done', '-print-settings', [n + 'x', o.duplex ? (o.short ? 'duplexshort' : 'duplexlong') : 'simplex', 'noscale', 'paper=' + paper.toLowerCase()].join(','), f]
    : ['-d', name, '-n', String(n), '-t', String(o.title || 'Easy Print').slice(0, 80), '-o', 'media=' + paper, '-o', 'sides=' + (o.duplex ? 'two-sided-' + (o.short ? 'short' : 'long') + '-edge' : 'one-sided'), '-o', 'print-scaling=none', '-o', 'collate=true', '--', f];
  try { await new Promise((ok, no) => execFile(exe, args, { timeout: 180000, windowsHide: true }, e => e ? no(new Error('print')) : ok())); } finally { setTimeout(() => fs.unlink(f, () => { }), WIN ? 20000 : 1000); }
});

// ---- saved passwords
on('v', (what, a) => {
  switch (what) {
    case 'info': return { saved: vault.size, code: vault.hasCode };
    case 'enter': return { ok: vault.enter(String(a)) };
    case 'code': return vault.setCode(String(a));
    case 'all': return vault.all(); case 'worked': return vault.worked(a); case 'add': return vault.add(a);
    case 'remove': return vault.remove(a | 0); case 'show': return vault.show(a | 0);
    case 'wipe': return vault.wipe(); case 'lock': return vault.lock();
    case 'hide': return win.setContentProtection(!!a);
  }
});

// ---- the PDF tools: their own window area, their own storage, no internet
const TOOLS = () => app.isPackaged ? path.join(process.resourcesPath, 'tools') : path.join(__dirname, 'tools');
const MIME = { html: 'text/html; charset=utf-8', js: 'text/javascript', mjs: 'text/javascript', css: 'text/css', json: 'application/json', wasm: 'application/wasm', svg: 'image/svg+xml', png: 'image/png', jpg: 'image/jpeg', woff2: 'font/woff2', woff: 'font/woff', ttf: 'font/ttf', otf: 'font/otf', ico: 'image/x-icon', pdf: 'application/pdf' };
/* one page per tool tab, by the tab's number; `at` is the one in front */
const tvs = new Map; let at = 0, made = [], ts = null; const SKIN = () => fs.readFileSync(path.join(__dirname, 'ui/tools.css'), 'utf8'), HOOK = () => fs.readFileSync(path.join(__dirname, 'ui/tools-page.js'), 'utf8');
function toolSession() {
  if (ts) return ts; ts = session.fromPartition('persist:tools'); const root = TOOLS(), H = { 'Cross-Origin-Opener-Policy': 'same-origin', 'Cross-Origin-Embedder-Policy': 'require-corp', 'Cross-Origin-Resource-Policy': 'same-origin', 'Cache-Control': 'no-cache' };
  ts.protocol.handle('app', async r => {
    const u = new URL(r.url); if (u.host != 'tools') return new Response('', { status: 404 }); let p = decodeURIComponent(u.pathname);
    if (p.startsWith('/__doc/')) { const [k, n] = p.slice(7).split('/'), d = tvs.has(+k) ? tvs.get(+k).given[+n] : null; return d ? new Response(d.data, { headers: { ...H, 'Content-Type': 'application/octet-stream' } }) : new Response('', { status: 404 }); }
    const f = path.normalize(path.join(root, p)); if (!f.startsWith(root + path.sep)) return new Response('', { status: 404 });
    try { const st = await fs.promises.stat(f); if (!st.isFile()) throw 0; const s = fs.createReadStream(f); return new Response(require('stream').Readable.toWeb(s), { headers: { ...H, 'Content-Length': String(st.size), 'Content-Type': MIME[f.split('.').pop()] || 'application/octet-stream' } }); } catch { return new Response('', { status: 404 }); }
  });
  ts.webRequest.onBeforeRequest({ urls: ['http://*/*', 'https://*/*', 'ws://*/*', 'wss://*/*'] }, (d, cb) => cb({ cancel: true })); ts.setPermissionRequestHandler((w, p, cb) => cb(p == 'clipboard-sanitized-write'));
  ts.on('will-download', (e, it, from) => { const k = ([...tvs].find(([, t]) => t.v.webContents == from) || [0])[0]; const dir = fs.mkdtempSync(path.join(app.getPath('temp'), 'easypdf-')), name = path.basename(it.getFilename()) || 'file', f = path.join(dir, name); it.setSavePath(f); it.once('done', (x, st) => { if (st != 'completed' || !win) return; made.push(f); win.webContents.send('made', { id: made.length - 1, name, tab: k }); }); });
  return ts;
}
function dropTool(k) { const t = tvs.get(k); if (!t) return; tvs.delete(k); if (win) win.contentView.removeChildView(t.v); t.v.webContents.close(); }
const box = b => ({ x: b.x | 0, y: b.y | 0, width: Math.max(1, b.w | 0), height: Math.max(1, b.h | 0) });
on('toolOpen', async (k, id, docs, b) => {
  if (!/^[a-z0-9-]+$/.test(id) || !fs.existsSync(path.join(TOOLS(), id + '.html'))) throw new Error('tool'); dropTool(k); const given = docs.map(d => ({ name: String(d.name), data: Buffer.from(d.data) }));
  const v = new WebContentsView({ webPreferences: { session: toolSession(), sandbox: true, contextIsolation: true, nodeIntegration: false, spellcheck: false } }); v.setBackgroundColor('#f4f5f7'); v.setVisible(false); tvs.set(k, { v, given }); const here = () => tvs.has(k) && tvs.get(k).v == v; win.contentView.addChildView(v); v.setBounds(box(b));
  const w = v.webContents; w.setWindowOpenHandler(() => ({ action: 'deny' })); w.on('will-navigate', e => { const u = new URL(e.url); if (u.protocol != 'app:' || u.host != 'tools' || !u.pathname.endsWith('/' + id + '.html')) { e.preventDefault(); if (win) win.webContents.send('toolLeft', k); } });
  w.on('dom-ready', () => w.insertCSS(SKIN()).catch(() => { })); w.on('will-prevent-unload', e => e.preventDefault()); await w.loadURL('app://tools/' + id + '.html'); if (!here()) return false;
  await w.executeJavaScript(`(${HOOK()})(${JSON.stringify(given.map(d => d.name))}, ${+k})`); await w.executeJavaScript(fs.readFileSync(path.join(__dirname, 'ui/tip.js'), 'utf8')).catch(() => { }); return here();
});
on('toolBox', (k, b) => { const t = tvs.get(k); if (t) t.v.setBounds(box(b)); });
on('toolShow', (k, s) => { const t = tvs.get(k); if (!t) return; if (s) { at = k; for (const [i, o] of tvs) if (i != k) o.v.setVisible(false); } const was = t.v.getVisible(); t.v.setVisible(!!s); if (s && !was) t.v.webContents.focus(); }); on('toolClose', dropTool);
/* the open tool's own controls, for Claude to read and use */
const CTL = function (acts) {
  const seen = e => { const r = e.getBoundingClientRect(), s = getComputedStyle(e); return r.width > 1 && r.height > 1 && s.visibility != 'hidden' && s.display != 'none' && !e.closest('.easy-hide'); }, cut = s => String(s || '').replace(/\s+/g, ' ').trim().slice(0, 90);
  const label = e => cut(e.getAttribute('aria-label') || e.labels && e.labels[0] && e.labels[0].textContent || e.placeholder || e.title || e.textContent || e.name || e.id || e.previousElementSibling && e.previousElementSibling.textContent), list = [...document.querySelectorAll('input:not([type=file]):not([type=hidden]),select,textarea,button,[role=button],[contenteditable=true]')].filter(e => (seen(e) || /checkbox|radio/.test(e.type) && e.labels && e.labels[0] && seen(e.labels[0]))).slice(0, 80); const bad = [];
  if (acts) { const old = window.__easy || []; for (const a of acts) { const e = old[a.control - 1]; if (!e || !e.isConnected) { bad.push(a.control); continue; } if (a.value === undefined || a.value === null) { e.click(); continue; } const v = a.value; if (e.type == 'checkbox' || e.type == 'radio') { if (e.checked != (v === true || v === 'true')) e.click(); continue; } if (e.tagName == 'SELECT') { const o = [...e.options].find(o => o.value == v || cut(o.textContent).toLowerCase() == String(v).toLowerCase()); if (!o) { bad.push(a.control); continue; } e.value = o.value; } else if (e.isContentEditable) e.textContent = v; else { const p = Object.getPrototypeOf(e), d = Object.getOwnPropertyDescriptor(p, 'value'); d.set.call(e, String(v)); } e.dispatchEvent(new Event('input', { bubbles: true })); e.dispatchEvent(new Event('change', { bubbles: true })); } return { bad }; }
  window.__easy = list; const text = cut((document.getElementById('tool-uploader') || document.body).innerText).slice(0, 90), out = [...document.querySelectorAll('textarea,pre')].filter(seen).map(e => e.value || e.textContent).join('\n').slice(0, 6000);
  return { controls: list.map((e, i) => ({ control: i + 1, kind: e.tagName == 'SELECT' ? 'choice' : e.tagName == 'INPUT' ? e.type : e.tagName == 'TEXTAREA' ? 'text' : 'button', name: label(e), ...(e.disabled ? { disabled: true } : {}), ...(e.tagName == 'SELECT' ? { value: e.value, options: [...e.options].slice(0, 30).map(o => cut(o.textContent)) } : /checkbox|radio/.test(e.type) ? { value: e.checked } : 'value' in e && e.tagName != 'BUTTON' && e.type != 'password' ? { value: cut(e.value) } : {}) })), screen: text, text: out };
};
on('toolCtl', async acts => { const t = tvs.get(at); if (!t) return null; return t.v.webContents.executeJavaScript(`(${CTL})(${JSON.stringify(acts || null)})`); });
on('toolPic', async () => { const t = tvs.get(at); if (!t) return null; const p = await t.v.webContents.capturePage(); return p.resize({ width: Math.min(1100, p.getSize().width) }).toJPEG(80); });
on('ai', async (what, a) => {
  if (what == 'info') return { key: ai.has, model: ['sonnet', 'opus'].includes(set.model) ? set.model : 'haiku' }; if (what == 'key') return ai.set(a); if (what == 'model') { set.model = ['sonnet', 'opus'].includes(a) ? a : 'haiku'; write('settings.json', JSON.stringify(set)); return true; }
  if (what == 'stop') return ai.stop(); if (what == 'ask') return ai.ask(a, set.model, t => win && win.webContents.send('said', t));
});
app.setAboutPanelOptions({ applicationName: 'Easy Print', applicationVersion: VER.replace(/^(\d+\.\d+)\.0$/, '$1'), version: '', copyright: 'GNU AGPL 3' });
/* Mac: the same menus at the top of the screen */
on('menus', tree => {
  if (!MAC) return; const send = id => () => { if (!win) create(); else win.webContents.send('act', id); }, key = { tab: 'Cmd+T', open: 'Cmd+O', save: 'Cmd+S', print: 'Cmd+P', close: 'Cmd+W' }, line = { type: 'separator' };
  const make = l => l.map(x => !x ? line : x.items ? { label: String(x.label), submenu: make(x.items) } : { label: String(x.label), click: send(String(x.id)), ...(key[x.id] ? { accelerator: key[x.id] } : {}) }), top = tree.map(m => ({ label: String(m.label), submenu: make(m.items) }));
  const edit = top.find(m => m.label == 'Edit'); if (edit) edit.submenu = [{ label: 'Undo', accelerator: 'Cmd+Z', click: send('undo'), registerAccelerator: false }, line, { role: 'cut' }, { role: 'copy' }, { role: 'paste' }, { role: 'selectAll' }, line, ...edit.submenu];
  Menu.setApplicationMenu(Menu.buildFromTemplate([{ label: 'Easy Print', submenu: [{ role: 'about', label: 'About Easy Print' }, line, { label: 'Settings…', accelerator: 'Cmd+,', click: send('settings') }, line, { role: 'hide', label: 'Hide Easy Print' }, { role: 'hideOthers' }, { role: 'unhide' }, line, { role: 'quit', label: 'Quit Easy Print' }] }, ...top, { label: 'View', submenu: [{ label: 'All pages', click: send('view0') }, { label: 'One page', click: send('view1') }, { label: 'Two pages', click: send('view2') }, { label: 'Three pages', click: send('view3') }, line, { role: 'togglefullscreen' }] }, { role: 'windowMenu' }]));
});
on('madeSave', async i => { if (!made[i]) return ''; const r = await dialog.showSaveDialog(win, { defaultPath: path.basename(made[i]) }); if (r.canceled) return ''; await fs.promises.copyFile(made[i], r.filePath); return path.basename(r.filePath); });
on('madeOpen', async i => made[i] ? { name: path.basename(made[i]), data: await fs.promises.readFile(made[i]) } : null);
app.on('will-quit', () => { for (const f of made) try { fs.rmSync(path.dirname(f), { recursive: true, force: true }); } catch { /* in use */ } });

// ---- a laid-out table to a PDF, drawn by a window nobody sees
let sheetHtml = '';
on('toPdf', async html => {
  const s = session.fromPartition('sheet'); if (!s.protocol.isProtocolHandled('app')) { s.protocol.handle('app', () => new Response(sheetHtml, { headers: { 'Content-Type': 'text/html; charset=utf-8', 'Content-Security-Policy': "default-src 'none'; style-src 'unsafe-inline'" } })); s.webRequest.onBeforeRequest({ urls: ['http://*/*', 'https://*/*', 'file://*/*'] }, (d, cb) => cb({ cancel: true })); }
  sheetHtml = String(html); const w = new BrowserWindow({ show: false, webPreferences: { session: s, sandbox: true, javascript: false } });
  try { await w.loadURL('app://sheet/'); return await w.webContents.printToPDF({ preferCSSPageSize: true, printBackground: true, margins: { marginType: 'none' } }); } finally { sheetHtml = ''; w.destroy(); }
});
