/* node release.mjs <updates folder>: packs this code, signs it and writes easy-pdf.json */
import crypto from 'crypto'; import fs from 'fs'; import path from 'path'; import { createRequire } from 'module';
const out = process.argv[2], req = createRequire(import.meta.resolve('@electron/packager')), asar = await import(req.resolve('@electron/asar')), v = JSON.parse(fs.readFileSync('package.json')).version, t = fs.mkdtempSync('/tmp/asar-');
for (const f of ['boot.js', 'main.js', 'preload.js', 'update.js', 'ai.js', 'update.pub', 'vault.js', 'package.json', 'ui', 'LICENSE', 'NOTICES.txt']) fs.cpSync(f, path.join(t, f), { recursive: true });
const file = `easy-pdf/${v}.bin`; fs.rmSync(path.join(out, 'easy-pdf'), { recursive: true, force: true }); fs.mkdirSync(path.join(out, 'easy-pdf'), { recursive: true }); await asar.createPackage(t, path.join(out, 'x.asar')); fs.renameSync(path.join(out, 'x.asar'), path.join(out, file));
const b = fs.readFileSync(path.join(out, file)), m = { v, file, size: b.length, sha: crypto.createHash('sha256').update(b).digest('hex'), shell: 1 }; m.sig = crypto.sign(null, Buffer.from(['easy-pdf', m.v, m.file, m.size, m.sha, m.shell].join('|')), fs.readFileSync('/home/claude/easypdf/keys/easy-update.key')).toString('base64');
fs.writeFileSync(path.join(out, 'easy-pdf.json'), JSON.stringify(m)); fs.rmSync(t, { recursive: true }); console.log(m);
