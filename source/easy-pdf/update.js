'use strict';
/* Updates: a signed copy of the app's own code (app.asar), kept in the user's app folder. The big parts (Electron, tools) come with the setup. */
const fs = require('original-fs'), path = require('path'), crypto = require('crypto'), { app, net } = require('electron');
const HOME = process.env.EASY_UPDATES && !app.isPackaged ? process.env.EASY_UPDATES : 'https://raw.githubusercontent.com/jagadamba246874-sketch/easy-updates/main/', SHELL = 1;
const KEY = crypto.createPublicKey(require('fs').readFileSync(path.join(__dirname, 'update.pub')));
const dir = () => path.join(app.getPath('userData'), 'update'), at = n => path.join(dir(), n);
const newer = (a, b) => { const x = a.split('.').map(Number), y = b.split('.').map(Number); for (let i = 0; i < 3; i++) if ((x[i] || 0) != (y[i] || 0)) return (x[i] || 0) > (y[i] || 0); return false; };
const text = m => ['easy-pdf', m.v, m.file, m.size, m.sha, m.shell].join('|');
const good = m => !!m && /^\d+\.\d+\.\d+$/.test(m.v) && /^[\w.\-/]+$/.test(m.file) && !m.file.includes('..') && /^[0-9a-f]{64}$/.test(m.sha) && m.size > 0 && m.size < 9e7 && crypto.verify(null, Buffer.from(text(m)), KEY, Buffer.from(String(m.sig), 'base64'));
const sha = b => crypto.createHash('sha256').update(b).digest('hex');
const read = () => { try { const m = JSON.parse(fs.readFileSync(at('current.json'), 'utf8')); return good(m) ? m : null; } catch { return null; } };
const save = (n, s) => { fs.writeFileSync(at(n + '.tmp'), s, { mode: 0o600 }); fs.renameSync(at(n + '.tmp'), at(n)); };
/* which code to start: the newest checked copy, or the one that came with the setup */
exports.pick = own => {
  const m = read(); if (!m || !newer(m.v, own) || m.shell > SHELL) return null; const f = at(m.v + '.asar');
  try { const last = fs.existsSync(at('starting')) ? fs.readFileSync(at('starting'), 'utf8') : ''; if (last == m.v + ' 2') { fs.writeFileSync(at('bad'), m.v); fs.rmSync(at('current.json')); fs.rmSync(at('starting')); return null; } if (sha(fs.readFileSync(f)) != m.sha) return null; fs.writeFileSync(at('starting'), m.v + (last == m.v + ' 1' ? ' 2' : ' 1')); return { v: m.v, file: f }; } catch { return null; }
};
exports.started = () => { try { fs.rmSync(at('starting'), { force: true }); } catch { } };
exports.check = async now => {
  const r = await net.fetch(HOME + 'easy-pdf.json?t=' + Date.now(), { cache: 'no-store' }); if (r.status == 404) return ''; if (!r.ok) throw new Error('net'); const m = await r.json(); if (!good(m)) throw new Error('sign'); if (!newer(m.v, now) || m.shell > SHELL) return '';
  fs.mkdirSync(dir(), { recursive: true }); try { if (fs.readFileSync(at('bad'), 'utf8') == m.v) return ''; } catch { }
  const old = read(); if (old && old.v == m.v) try { if (sha(fs.readFileSync(at(m.v + '.asar'))) == m.sha) return m.v; } catch { }
  const d = await net.fetch(HOME + m.file); if (!d.ok) throw new Error('net'); const b = Buffer.from(await d.arrayBuffer()); if (b.length != m.size || sha(b) != m.sha) throw new Error('sign');
  save(m.v + '.asar', b); save('current.json', JSON.stringify(m)); for (const f of fs.readdirSync(dir())) if (f.endsWith('.asar') && f != m.v + '.asar' && f != now + '.asar') try { fs.rmSync(at(f)); } catch { } return m.v;
};
