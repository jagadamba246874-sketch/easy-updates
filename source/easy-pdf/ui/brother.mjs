/* Prints to Brother host-based lasers. Wire format and line encoder ported from brlaser,
 * Copyright 2013 Peter De Wachter (https://github.com/pdewacht/brlaser), GNU GPL 2 or later. */
const MAX = 16350, BAND = 64, DOTS = 600 / 72, dots = f => f ? DOTS * 2 : DOTS;
export const ORIGIN = [8, 16];
export function area(w, h, f) { return { bytes: (Math.floor((w - 16) * dots(f)) + 7) >> 3, lines: Math.floor((h - 24) * dots(f)) }; }
const ascii = s => Uint8Array.from(s, c => c.charCodeAt(0) & 255), clean = s => (s.replace(/[^\x20-\x7e]|["\\]/g, ' ').slice(0, 70)) || 'Easy Print';
export const begin = name => ascii('\0'.repeat(128) + '\x1b%-12345X@PJL\n@PJL JOB NAME="' + clean(name) + '"\n');
/** Sent once: the printer keeps the resolution of the first page for the whole job. */
export function head(paper, duplex, fine) {
  return ascii('\x1b%-12345X@PJL\n@PJL SET RAS1200MODE = ' + (fine ? 'TRUE' : 'FALSE') + '\n@PJL SET RESOLUTION = 600\n@PJL SET ECONOMODE = OFF\n@PJL SET SOURCETRAY = AUTO\n@PJL SET MEDIATYPE = PLAIN\n@PJL SET PAPER = ' + paper + '\n@PJL SET PAGEPROTECT = AUTO\n@PJL SET ORIENTATION = PORTRAIT\n@PJL ENTER LANGUAGE = PCL\n\x1bE\x1b&l1X' + (duplex ? '\x1b&l2S' : ''));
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

/* two round dots at 45 degrees per tile, both growing the same way round so neighbours never join early: 106 lines per inch; photo pages always use 600 dpi, because a full one at 1200 is more than the printer's 8 MB can hold */
const screen = n => { const v = [], s = new Uint8Array(n * n); for (let i = 0; i < n * n; i++) { const x = i % n + .5, y = Math.floor(i / n) + .5; const f = Math.round((Math.cos(2 * Math.PI * (x + y) / n) + Math.cos(2 * Math.PI * (x - y) / n)) * 1e6) / 1e6, h = n / 2; let best = 1e9, t = 0; for (let k = 0; k < 2; k++) { const dx = ((x - (f > 0 ? k * h : h - k * h) + h) % n + n) % n - h, dy = ((y - k * h + h) % n + n) % n - h, d = dx * dx + dy * dy; if (d < best) { best = d; t = ((dy + h) * n + dx + h) * 1e-7 + k * 1e-9; } } v.push(f + t); } v.map((_, i) => i).sort((a, b) => v[b] - v[a]).forEach((i, k) => { s[i] = (k + .5) * 256 / (n * n); }); return s; };
/* toner spreads, so greys are laid down lighter; nearly black stays solid */
const tone = k => Uint8Array.from({ length: 256 }, (_, i) => { const ink = 1 - i / 255; return ink > .95 ? 255 : Math.round(255 * ink ** k); });
const SCREEN = screen(8), FINE = screen(16), PHOTO = tone(1.35), plain = i => Math.max(0, Math.min(1, (1 - i / 255 - .04) / .84)), TEXT = Uint8Array.from({ length: 256 }, (_, i) => Math.round(255 * plain(i)));
/* how dark a grey really came out on an HL-L2320D at 1200 dpi: [ink laid down, darkness seen] */
const SEEN = [[0, 0], [0.021, 0.09], [0.052, 0.2], [0.087, 0.26], [0.149, 0.35], [0.201, 0.51], [0.242, 0.62], [0.283, 0.72], [0.36, 0.77], [0.466, 0.84], [0.601, 0.94], [1, 1]];
const TEXT_FINE = Uint8Array.from({ length: 256 }, (_, i) => { const ink = 1 - i / 255, k = SEEN.findIndex((s, n) => n && ink <= s[1]), [a, b] = SEEN[k - 1], [c, d] = SEEN[k]; return ink >= .88 ? 255 : Math.round(255 * (.95 * (a + (c - a) * (ink - b) / (d - b)) + .05 * plain(i))); });
export function toBits(px, w, rows, y0, text, bits, bytes, fine) {
  const t = text ? fine ? TEXT_FINE : TEXT : PHOTO, S = fine ? FINE : SCREEN, n = fine ? 16 : 8; let p = 0;
  for (let r = 0; r < rows; r++) { const base = (y0 + r) % n * n, at = (y0 + r) * bytes; let c = 0; for (let x = 0; x < w; x++, p += 4) { const k = S[base + c]; if (++c == n) c = 0; const R = px[p], G = px[p + 1], B = px[p + 2]; if ((R & G & B) == 255) continue; if (t[R * 77 + G * 151 + B * 28 >> 8] > k) bits[at + (x >> 3)] |= 128 >> (x & 7); } }
}
/** True when a fair part of a small picture of the page has the smooth greys of a photo. */
export function photo(px, w, h) {
  const B = 12; let pics = 0, all = 0; for (let by = 0; by + B <= h; by += B) for (let bx = 0; bx + B <= w; bx += B) { let mid = 0, bins = 0; for (let y = 0; y < B; y++) for (let x = 0; x < B; x++) { const p = ((by + y) * w + bx + x) * 4, g = px[p] * 77 + px[p + 1] * 151 + px[p + 2] * 28 >> 8; if (g > 25 && g < 230) { mid++; bins |= 1 << (g >> 3); } } all++; if (mid > B * B * .6) { let n = 0; for (let b = bins; b; b &= b - 1) n++; if (n >= 3) pics++; } } return all > 0 && pics > all * .05;
}
