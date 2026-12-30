/* Everything that reads or writes PDF data. */
import * as pdfjs from './lib/pdf.min.mjs';
pdfjs.GlobalWorkerOptions.workerSrc = 'lib/pdf.worker.min.mjs';
const L = window.PDFLib, B = new URL('lib/', location.href).href;
export const read = (bytes, password) => pdfjs.getDocument({ data: bytes.slice(), password, cMapUrl: B + 'cmaps/', cMapPacked: true, standardFontDataUrl: B + 'standard_fonts/', wasmUrl: B + 'wasm/', iccUrl: B + 'iccs/', isEvalSupported: false, enableXfa: false, verbosity: 0 }).promise;
export const needsPassword = e => e && e.name == 'PasswordException';

/** Runs qpdf on one file. Returns the new file, or null when it could not. */
export async function qpdf(bytes, args) {
  const q = await window.Module({ locateFile: () => B + 'qpdf.wasm', noInitialRun: true, print() { }, printErr() { } });
  q.FS.writeFile('/in.pdf', bytes); let c; try { c = q.callMain(['/in.pdf', ...args, '/out.pdf']); } catch (e) { c = e && e.status !== undefined ? e.status : 2; }
  if (c != 0 && c != 3) return null; try { return q.FS.readFile('/out.pdf'); } catch { return null; }
}
export const unlock = (b, pw) => qpdf(b, ['--password=' + pw, '--decrypt']);

export async function photo(bytes, name) {
  const d = await L.PDFDocument.create(), jpg = bytes[0] == 0xff && bytes[1] == 0xd8, bm = await createImageBitmap(new Blob([bytes]), { imageOrientation: 'from-image' });
  let im; const raw = jpg && await createImageBitmap(new Blob([bytes]), { imageOrientation: 'none' }).catch(() => null);
  if (jpg && raw && raw.width == bm.width && raw.height == bm.height && !turned(bytes)) im = await d.embedJpg(bytes);
  else { const c = new OffscreenCanvas(bm.width, bm.height), g = c.getContext('2d'); g.fillStyle = '#fff'; g.fillRect(0, 0, c.width, c.height); g.drawImage(bm, 0, 0); im = await d.embedJpg(new Uint8Array(await (await c.convertToBlob({ type: 'image/jpeg', quality: .93 })).arrayBuffer())); }
  const wide = bm.width > bm.height, W = wide ? 842 : 595, H = wide ? 595 : 842, s = Math.min(W / bm.width, H / bm.height), p = d.addPage([W, H]); p.drawImage(im, { x: (W - bm.width * s) / 2, y: (H - bm.height * s) / 2, width: bm.width * s, height: bm.height * s });
  d.setTitle(name); return d.save();
}
/* a JPEG that carries a turn or mirror note */
function turned(b) { for (let i = 2; i < Math.min(b.length - 12, 65536);) { if (b[i] != 0xff) return false; const m = b[i + 1], n = b[i + 2] << 8 | b[i + 3]; if (m == 0xe1 && b[i + 4] == 0x45 && b[i + 5] == 0x78) { const t = i + 10, le = b[t] == 0x49, u = (o, k) => { let v = 0; for (let j = 0; j < k; j++) v |= b[t + o + j] << 8 * (le ? j : k - 1 - j); return v; }, d = u(4, 4); for (let j = 0, c = u(d, 2); j < c; j++) if (u(d + 2 + j * 12, 2) == 0x112) return u(d + 10 + j * 12, 2) > 1; return false; } if (m == 0xda) return false; i += 2 + n; } return false; }

export const PAPER = { A4: [595, 842], A5: [420, 595], Legal: [612, 1008] };
/** Sheets laid out in real millimetres are never scaled. */
export const fixed = (e, o) => e.doc.exact ? { ...o, mar: 'page', ori: 'auto', exact: true } : o;
/** Where a page lands on the paper, in points from the top left, with the paper the way you hold it. box is the inked part for Narrow. */
export function place(w, h, o, box) {
  const [a, b] = PAPER[o.paper], turn = o.ori == 'auto' ? w > h : o.ori == 'wide', W = turn ? b : a, H = turn ? a : b;
  /* real size, but a page bigger than the paper is made to fit instead of being cut */
  if (o.mar == 'page' && !o.exact && (w > W + 3 || h > H + 3)) return place(w, h, { ...o, mar: 'fit' });
  if (o.mar == 'page') return { W, H, turn, s: 1, x: (W - w) / 2, y: (H - h) / 2 };
  if (o.mar == 'custom') { const m = (o.mm || [10, 10, 10, 10]).map(v => v * 72 / 25.4), s = Math.max(.02, Math.min((W - m[1] - m[3]) / w, (H - m[0] - m[2]) / h)); return { W, H, turn, s, x: m[3] + (W - m[1] - m[3] - w * s) / 2, y: m[0] + (H - m[0] - m[2] - h * s) / 2 }; }
  const k = o.mar == 'narrow' && box && box[2] - box[0] > 9 && box[3] - box[1] > 9 ? box : [0, 0, w, h], whole = k[0] == 0 && k[1] == 0 && k[2] == w && k[3] == h, m = o.mar == 'narrow' ? 36 : 0, mx = Math.max(m, turn ? 17 : 12), my = Math.max(m, turn ? 12 : 17), bw = k[2] - k[0], bh = k[3] - k[1];
  let s = Math.min((W - 2 * mx) / bw, (H - 2 * my) / bh); if (!whole) s = Math.min(s, 2);
  return { W, H, turn, s, x: (W - bw * s) / 2 - k[0] * s, y: (whole ? (H - bh * s) / 2 : my) - k[1] * s };
}

const open = b => L.PDFDocument.load(b, { ignoreEncryption: true, updateMetadata: false });
/** list: [{doc:{bytes}, i, rot, w, h, box}] or null for an empty side -> a PDF whose pages are upright sheets of paper. */
export async function sheets(list, o, backs180) {
  const out = await L.PDFDocument.create(), src = new Map, [pw, ph] = PAPER[o.paper]; let n = 0;
  for (const e of list) {
    const pg = out.addPage([pw, ph]), k = n++; if (!e) continue;
    if (!src.has(e.doc)) { const flat = await qpdf(e.doc.bytes, ['--generate-appearances', '--flatten-annotations=print']); src.set(e.doc, await open(flat || e.doc.bytes)); }
    const p = src.get(e.doc).getPage(e.i), c = p.getCropBox(), R = ((p.getRotation().angle + e.rot) % 360 + 360) % 360, bw = c.width, bh = c.height;
    if (!p.node.Contents()) continue;
    const f = await out.embedPage(p, { left: c.x, bottom: c.y, right: c.x + bw, top: c.y + bh }), q = place(e.w, e.h, fixed(e, o), e.box);
    // form units -> page upright, y up
    let M = R == 90 ? [0, -1, 1, 0, 0, bw] : R == 180 ? [-1, 0, 0, -1, bw, bh] : R == 270 ? [0, 1, -1, 0, bh, 0] : [1, 0, 0, 1, 0, 0];
    const z = q.s * e.w / (R % 180 ? bh : bw); M = mul(M, [z, 0, 0, z, q.x, q.H - q.y - e.h * q.s]);
    if (q.turn) M = mul(M, [0, -1, 1, 0, 0, ph]);
    if (backs180 && k % 2) M = mul(M, [-1, 0, 0, -1, pw, ph]);
    await f.embed(); const name = pg.node.newXObject('P', f.ref);
    pg.pushOperators(L.pushGraphicsState(), L.concatTransformationMatrix(...M), L.drawObject(name), L.popGraphicsState());
  }
  return out.save();
}
/* first a, then b */
function mul(a, b) { return [a[0] * b[0] + a[1] * b[2], a[0] * b[1] + a[1] * b[3], a[2] * b[0] + a[3] * b[2], a[2] * b[1] + a[3] * b[3], a[4] * b[0] + a[5] * b[2] + b[4], a[4] * b[1] + a[5] * b[3] + b[5]]; }

/** The chosen pages as a normal PDF. */
export async function gather(list) {
  const d = list[0].doc; if (list.length == d.pdf.numPages && list.every((e, k) => e.doc == d && e.i == k && !e.rot)) return d.bytes;
  const out = await L.PDFDocument.create(), src = new Map;
  for (const e of list) if (!src.has(e.doc)) src.set(e.doc, { d: await open(e.doc.bytes), want: [] });
  list.forEach((e, k) => src.get(e.doc).want.push([k, e])); const all = [];
  for (const s of src.values()) { const c = await out.copyPages(s.d, s.want.map(x => x[1].i)); s.want.forEach(([k, e], j) => { if (e.rot) c[j].setRotation(L.degrees((c[j].getRotation().angle + e.rot) % 360)); all[k] = c[j]; }); }
  all.forEach(p => out.addPage(p)); return out.save();
}
async function each(bytes, f) { const d = await open(bytes), font = await d.embedFont(L.StandardFonts.HelveticaBold), ps = d.getPages(); ps.forEach((p, i) => f(p, i, ps.length, font)); return d.save(); }
/* a place on the page as it is seen, whatever its stored turn */
function seen(p, x, y) { const c = p.getCropBox(), r = (p.getRotation().angle % 360 + 360) % 360, W = r % 180 ? c.height : c.width; return { r, W, H: r % 180 ? c.width : c.height, at: (u, v) => r == 90 ? { x: c.x + c.width - v, y: c.y + u } : r == 180 ? { x: c.x + c.width - u, y: c.y + c.height - v } : r == 270 ? { x: c.x + v, y: c.y + c.height - u } : { x: c.x + u, y: c.y + v } }; }
export const number = b => each(b, (p, i, n, font) => { const s = seen(p), t = String(i + 1); p.drawText(t, { ...s.at((s.W - font.widthOfTextAtSize(t, 10)) / 2, 20), size: 10, font, rotate: L.degrees(s.r), color: L.rgb(.25, .25, .25) }); });
export const mark = (b, text) => each(b, (p, i, n, font) => { const s = seen(p), a = Math.atan2(s.H, s.W), size = Math.min(110, Math.hypot(s.W, s.H) * .62 / font.widthOfTextAtSize(text, 1)), w = font.widthOfTextAtSize(text, size) / 2, q = size * .35; p.drawText(text, { ...s.at(s.W / 2 - Math.cos(a) * w + Math.sin(a) * q, s.H / 2 - Math.sin(a) * w - Math.cos(a) * q), size, font, rotate: L.degrees(s.r + a * 180 / Math.PI), color: L.rgb(.5, .5, .5), opacity: .28 }); });
export const canMark = async t => { try { (await (await L.PDFDocument.create()).embedFont(L.StandardFonts.HelveticaBold)).encodeText(t); return true; } catch { return false; } };
export async function blank(w, h) { const d = await L.PDFDocument.create(); d.addPage([w, h]); return d.save(); }
export async function text(doc, list) { const o = []; for (const e of list) { const c = await (await e.doc.pdf.getPage(e.i + 1)).getTextContent(); o.push(c.items.map(t => t.str + (t.hasEOL ? '\n' : '')).join('')); } return o.join('\n\n'); }

/** Draws page e at scale k, turned the way it is shown. */
export async function draw(e, k, canvas) {
  const p = await e.doc.pdf.getPage(e.i + 1), v = p.getViewport({ scale: k, rotation: (p.rotate + e.rot) % 360 }); canvas.width = Math.max(1, Math.round(v.width)); canvas.height = Math.max(1, Math.round(v.height));
  const g = canvas.getContext('2d'); g.fillStyle = '#fff'; g.fillRect(0, 0, canvas.width, canvas.height); await p.render({ canvas, canvasContext: g, viewport: v }).promise; return canvas;
}
/** The inked part of a page in points. */
export async function ink(e) {
  const k = Math.min(1, 900 / Math.max(e.w, e.h)), c = await draw(e, k, document.createElement('canvas')), W = c.width, H = c.height, d = new Uint32Array(c.getContext('2d').getImageData(0, 0, W, H).data.buffer); let l = W, t = H, r = -1, b = -1;
  for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) if ((d[y * W + x] & 0xf0f0f0) != 0xf0f0f0) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; b = y; }
  return r < 0 ? null : [Math.max(0, (l - 1) / k), Math.max(0, (t - 1) / k), Math.min(e.w, (r + 2) / k), Math.min(e.h, (b + 2) / k)];
}
