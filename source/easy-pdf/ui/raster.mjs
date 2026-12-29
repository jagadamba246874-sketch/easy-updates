/* A finished sheet to the printer's own language. */
import * as Bro from './brother.mjs';
/** q: auto, text or photo. fine prints 1200 dots per inch, drawn in strips so that memory stays small. */
export async function side(pdf, n, paper, q, fine) {
  const { bytes, lines } = Bro.area(...paper, fine), K = (fine ? 1200 : 600) / 72, w = bytes * 8, p = await pdf.getPage(n), draw = async (c, h, k, ox, oy) => { c.width = c === small ? c.width : w; c.height = h; const g = c.getContext('2d', { willReadFrequently: true }); g.fillStyle = '#fff'; g.fillRect(0, 0, c.width, h); await p.render({ canvas: c, canvasContext: g, intent: 'print', viewport: p.getViewport({ scale: k, offsetX: ox, offsetY: oy }) }).promise; return g; };
  const small = document.createElement('canvas'), c = document.createElement('canvas'); let text = q == 'text'; if (q == 'auto') { const v = p.getViewport({ scale: 700 / Math.max(paper[0], paper[1]) }); small.width = Math.ceil(v.width); const h = Math.ceil(v.height), g = await draw(small, h, v.scale, 0, 0); text = !Bro.photo(g.getImageData(0, 0, small.width, h).data, small.width, h); small.width = 0; }
  const bits = new Uint8Array(bytes * lines), strip = fine ? 1536 : lines; for (let top = 0; top < lines; top += strip) { const h = Math.min(strip, lines - top), g = await draw(c, h, K, -Bro.ORIGIN[0] * K, -Bro.ORIGIN[1] * K - top); for (let y = 0; y < h; y += 256) { const r = Math.min(256, h - y); Bro.toBits(g.getImageData(0, y, w, r).data, w, r, top + y, text, bits, bytes, fine); } }
  c.width = c.height = 0; p.cleanup(); return Bro.page(bits, lines, bytes);
}
export const empty = (paper, fine) => { const { bytes, lines } = Bro.area(...paper, fine); return Bro.page(null, lines, bytes); };
export { begin, finish } from './brother.mjs';
