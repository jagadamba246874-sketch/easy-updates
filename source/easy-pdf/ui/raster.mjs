/* A finished sheet to the printer's own language. */
import * as Bro from './brother.mjs';
const K = 600 / 72;
export async function side(pdf, n, paper, isText) {
  const { bytes, lines } = Bro.area(...paper), w = bytes * 8, p = await pdf.getPage(n), c = document.createElement('canvas'); c.width = w; c.height = lines;
  const g = c.getContext('2d', { willReadFrequently: true }); g.fillStyle = '#fff'; g.fillRect(0, 0, w, lines);
  await p.render({ canvas: c, canvasContext: g, intent: 'print', viewport: p.getViewport({ scale: K, offsetX: -Bro.ORIGIN[0] * K, offsetY: -Bro.ORIGIN[1] * K }) }).promise;
  const bits = new Uint8Array(bytes * lines); for (let y = 0; y < lines; y += 256) { const r = Math.min(256, lines - y); Bro.toBits(g.getImageData(0, y, w, r).data, w, r, y, isText, bits, bytes); }
  c.width = c.height = 0; p.cleanup(); return Bro.page(bits, lines, bytes);
}
export const empty = paper => { const { bytes, lines } = Bro.area(...paper); return Bro.page(null, lines, bytes); };
export { begin, finish } from './brother.mjs';
