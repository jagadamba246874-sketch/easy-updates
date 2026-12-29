/* Prints to Brother host-based lasers. Wire format and line encoder ported from brlaser,
 * Copyright 2013 Peter De Wachter (https://github.com/pdewacht/brlaser), GNU GPL 2 or later. */
const MAX = 16350, BAND = 64, DOTS = 600 / 72;
export const ORIGIN = [8, 16];
export function area(w, h) { return { bytes: (Math.floor((w - 16) * DOTS) + 7) >> 3, lines: Math.floor((h - 24) * DOTS) }; }
const ascii = s => Uint8Array.from(s, c => c.charCodeAt(0) & 255), clean = s => (s.replace(/[^\x20-\x7e]|["\\]/g, ' ').slice(0, 70)) || 'Easy PDF';
export function begin(name, paper, duplex) {
  return ascii('\0'.repeat(128) + '\x1b%-12345X@PJL\n@PJL JOB NAME="' + clean(name) + '"\n\x1b%-12345X@PJL\n@PJL SET RAS1200MODE = FALSE\n@PJL SET RESOLUTION = 600\n@PJL SET ECONOMODE = OFF\n@PJL SET SOURCETRAY = AUTO\n@PJL SET MEDIATYPE = PLAIN\n@PJL SET PAPER = ' + paper + '\n@PJL SET PAGEPROTECT = AUTO\n@PJL SET ORIENTATION = PORTRAIT\n@PJL ENTER LANGUAGE = PCL\n\x1bE\x1b&l1X' + (duplex ? '\x1b&l2S' : ''));
}
export function finish(name) { return ascii('\x1b%-12345X@PJL\n@PJL EOJ NAME="' + clean(name) + '"\n\x1b%-12345X\n'); }

/** bits: lines * bytes, 1 = black. null gives an empty side. */
export function page(bits, lines, bytes) {
  let out = new Uint8Array(1 << 18), n = 0, buf = new Uint8Array(bytes * 2 + 64), k = 0;
  const room = m => { if (n + m > out.length) { const o = new Uint8Array(Math.max(out.length * 2, n + m)); o.set(out.subarray(0, n)); out = o; } }, put = a => { room(a.length); out.set(a, n); n += a.length; };
  const add = v => { if (k == buf.length) { const b = new Uint8Array(k * 2); b.set(buf); buf = b; } buf[k++] = v; }, over = v => { if (v < 0) return; while (v >= 255) { add(255); v -= 255; } add(v); };
  const empty = new Uint8Array(bytes), row = y => bits ? bits.subarray(y * bytes, y * bytes + bytes) : empty, blank = l => { for (let i = 0; i < bytes; i++) if (l[i]) return false; return true; };
  const sub = (off, l, a, b) => { const c = b - a - 1; add(Math.min(off, 15) << 3 | Math.min(c, 7)); over(off - 15); over(c - 7); for (; a < b; a++) add(l[a]); };
  const full = l => { k = 0; if (blank(l)) return add(255); add(1); sub(0, l, 0, bytes); };
  const len = (l, r, first, end) => { let p = first, i = first, x = first + 1; while (x < end) { if (l[i] == r[i] && l[x] == r[x]) return i - first; if (l[i] == l[x] && l[i] == l[p]) return p - first; p = i; i = x; x++; } return end - first; };
  const diff = (l, r) => {
    k = 0; if (blank(l)) return add(255); add(0); let end = bytes; while (end > 0 && l[end - 1] == r[end - 1]) end--;
    let at = 0, edits = 0;
    for (;;) {
      const st = at; while (at < end && l[at] == r[at]) at++; const off = at - st; if (at == end) break;
      if (++edits == 254) { sub(off, l, at, end); break; }
      const s = len(l, r, at, end);
      if (s > 0) { sub(off, l, at, at + s); at += s; } else { let e = at; while (e < end && l[e] == l[at]) e++; const c = e - at - 2; add(128 | Math.min(off, 3) << 5 | Math.min(c, 31)); over(off - 3); over(c - 31); add(l[at]); at = e; }
    }
    buf[0] = edits;
  };
  let block = new Uint8Array(MAX + bytes * 2 + 1024), bn = 0, bl = 0;
  const push = () => { if (bn + k > block.length) { const b = new Uint8Array(bn + k); b.set(block.subarray(0, bn)); block = b; } block.set(buf.subarray(0, k), bn); bn += k; bl++; }, flush = () => { if (!bn) return; put(ascii((bn + 2) + 'w')); put([0, bl]); put(block.subarray(0, bn)); bn = bl = 0; };
  let ref = row(0); full(ref); push(); put(ascii('\x1b*b1030m'));
  for (let y = 1; y < lines; y++) { const l = row(y); if (y % BAND == 0) { flush(); full(l); } else { diff(l, ref); if (bn + k >= MAX) { flush(); full(l); } } push(); ref = l; }
  flush(); put(ascii('1030M\f')); return out.slice(0, n);
}

const SCREEN = (() => { const v = [], s = new Uint8Array(64); for (let i = 0; i < 64; i++) { const x = (i & 7) + .5, y = (i >> 3) + .5; v.push(Math.cos(2 * Math.PI * (x + y) / 8) + Math.cos(2 * Math.PI * (x - y) / 8) + i * 1e-6); } v.map((_, i) => i).sort((a, b) => v[b] - v[a]).forEach((i, k) => { s[i] = (k + .5) * 4; }); return s; })();
const PHOTO = new Uint8Array(256), TEXT = new Uint8Array(256);
for (let i = 0; i < 256; i++) { const ink = 1 - i / 255; PHOTO[i] = Math.round(255 * ink ** 1.35); TEXT[i] = Math.round(255 * Math.max(0, Math.min(1, (ink - .04) / .84))); }
/** RGBA pixels (w = bytes*8) to bits, written at row y0. */
export function toBits(px, w, rows, y0, text, bits, bytes) {
  const tone = text ? TEXT : PHOTO; let p = 0;
  for (let r = 0; r < rows; r++) { const base = (y0 + r & 7) << 3, at = (y0 + r) * bytes; for (let x = 0; x < w; x++, p += 4) { const R = px[p], G = px[p + 1], B = px[p + 2]; if ((R & G & B) == 255) continue; if (tone[R * 77 + G * 151 + B * 28 >> 8] > SCREEN[base | x & 7]) bits[at + (x >> 3)] |= 128 >> (x & 7); } }
}
