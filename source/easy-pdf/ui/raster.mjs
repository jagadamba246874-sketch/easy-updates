/* A finished sheet to the printer's own language. */
import * as Bro from './brother.mjs';
/* with a 1200 dpi page bigger than this the job is printed at 600 instead */
export const HEAVY = 2000000;
export async function isText(pdf, n, paper, q) {
  if (q != 'auto') return q == 'text'; const p = await pdf.getPage(n), v = p.getViewport({ scale: 700 / Math.max(paper[0], paper[1]) }), c = document.createElement('canvas'); c.width = Math.ceil(v.width); c.height = Math.ceil(v.height); const g = c.getContext('2d', { willReadFrequently: true }); g.fillStyle = '#fff'; g.fillRect(0, 0, c.width, c.height);
  await p.render({ canvas: c, canvasContext: g, intent: 'print', viewport: v }).promise; const t = !Bro.photo(g.getImageData(0, 0, c.width, c.height).data, c.width, c.height); c.width = 0; return t;
}
/** q: auto, text or photo. fine prints 1200 dots per inch, drawn in strips so that memory stays small. */
export async function side(pdf, n, paper, q, fine) {
  const { bytes, lines } = Bro.area(...paper, fine), K = (fine ? 1200 : 600) / 72, w = bytes * 8, p = await pdf.getPage(n), draw = async (c, h, k, ox, oy) => { c.width = w; c.height = h; const g = c.getContext('2d', { willReadFrequently: true }); g.fillStyle = '#fff'; g.fillRect(0, 0, c.width, h); await p.render({ canvas: c, canvasContext: g, intent: 'print', viewport: p.getViewport({ scale: k, offsetX: ox, offsetY: oy }) }).promise; return g; };
  const c = document.createElement('canvas'), text = await isText(pdf, n, paper, q);
  const strip = fine ? 1536 : lines, make = async text => { const bits = new Uint8Array(bytes * lines); for (let top = 0; top < lines; top += strip) { const h = Math.min(strip, lines - top), g = await draw(c, h, K, -Bro.ORIGIN[0] * K, -Bro.ORIGIN[1] * K - top); for (let y = 0; y < h; y += 256) { const r = Math.min(256, h - y); Bro.toBits(g.getImageData(0, y, w, r).data, w, r, top + y, text, bits, bytes, fine); } } return Bro.page(bits, lines, bytes); };
  const out = await make(text);
  c.width = c.height = 0; p.cleanup(); return out;
}
export const empty = (paper, fine) => { const { bytes, lines } = Bro.area(...paper, fine); return Bro.page(null, lines, bytes); };
export { begin, head, finish } from './brother.mjs';
