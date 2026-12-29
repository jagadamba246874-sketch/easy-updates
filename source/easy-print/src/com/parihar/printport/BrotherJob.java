/* PrintPort - prints to Brother host-based lasers.
 * The wire format and line encoder are ported from brlaser,
 * Copyright 2013 Peter De Wachter (https://github.com/pdewacht/brlaser).
 * Licensed under the GNU GPL, version 2 or (at your option) any later version. */
package com.parihar.printport;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/** Turns 1-bit rows (1 = black) into the printer's own language. No Android classes here. */
final class BrotherJob {
    interface Rows { /** fills the whole line, MSB first */ void next(byte[] line) throws IOException; }

    private static final int MAX_BLOCK = 16350, BAND = 64;

    static byte[] begin(String name) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (int i = 0; i < 128; i++) o.write(0);
        put(o, "\033%-12345X@PJL\n@PJL JOB NAME=\"" + clean(name) + "\"\n");
        return o.toByteArray();
    }

    static byte[] header(String paper, boolean duplex, boolean economy) { return header(paper, duplex, economy, false); }
    static byte[] header(String paper, boolean duplex, boolean economy, boolean fine) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        put(o, "\033%-12345X@PJL\n@PJL SET RAS1200MODE = " + (fine ? "TRUE" : "FALSE") + "\n@PJL SET RESOLUTION = 600\n"
            + "@PJL SET ECONOMODE = " + (economy ? "ON" : "OFF") + "\n"
            + "@PJL SET SOURCETRAY = AUTO\n@PJL SET MEDIATYPE = PLAIN\n"
            + "@PJL SET PAPER = " + paper + "\n@PJL SET PAGEPROTECT = AUTO\n"
            + "@PJL SET ORIENTATION = PORTRAIT\n@PJL ENTER LANGUAGE = PCL\n\033E\033&l1X");
        if (duplex) put(o, "\033&l2S");
        return o.toByteArray();
    }

    static byte[] end(String name) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        put(o, "\033%-12345X@PJL\n@PJL EOJ NAME=\"" + clean(name) + "\"\n\033%-12345X\n");
        return o.toByteArray();
    }

    static void page(OutputStream out, int lines, int lineBytes, Rows rows) throws IOException {
        byte[] line = new byte[lineBytes], ref = new byte[lineBytes];
        ByteArrayOutputStream block = new ByteArrayOutputStream(MAX_BLOCK + 1024);
        int inBlock = 0;
        Buf buf = new Buf(lineBytes * 2 + 64);
        rows.next(line);
        encodeFull(line, buf);
        block.write(buf.b, 0, buf.n); inBlock++;
        byte[] t = line; line = ref; ref = t;
        out.write(ascii("\033*b1030m"));
        for (int i = 1; i < lines; i++) {
            rows.next(line);
            if (i % BAND == 0) {
                flush(out, block, inBlock); inBlock = 0;
                encodeFull(line, buf);
            } else {
                encodeDiff(line, ref, buf);
                if (block.size() + buf.n >= MAX_BLOCK) {
                    flush(out, block, inBlock); inBlock = 0;
                    encodeFull(line, buf);
                }
            }
            block.write(buf.b, 0, buf.n); inBlock++;
            t = line; line = ref; ref = t;
        }
        flush(out, block, inBlock);
        out.write(ascii("1030M\f"));
    }

    private static void flush(OutputStream out, ByteArrayOutputStream block, int lines) throws IOException {
        if (block.size() == 0) return;
        out.write(ascii((block.size() + 2) + "w"));
        out.write(0); out.write(lines);
        block.writeTo(out);
        block.reset();
    }

    private static final class Buf {
        byte[] b; int n;
        Buf(int c) { b = new byte[c]; }
        void add(int v) { if (n == b.length) b = java.util.Arrays.copyOf(b, n * 2); b[n++] = (byte) v; }
        void add(byte[] s, int from, int to) { for (int i = from; i < to; i++) add(s[i]); }
    }

    private static boolean blank(byte[] l) { for (byte x : l) if (x != 0) return false; return true; }

    private static void overflow(int v, Buf o) {
        if (v < 0) return;
        while (v >= 255) { o.add(255); v -= 255; }
        o.add(v);
    }

    private static void substitute(int offset, byte[] l, int from, int to, Buf o) {
        int count = to - from - 1;
        o.add((Math.min(offset, 15) << 3) | Math.min(count, 7));
        overflow(offset - 15, o); overflow(count - 7, o);
        o.add(l, from, to);
    }

    private static void encodeFull(byte[] l, Buf o) {
        o.n = 0;
        if (blank(l)) { o.add(0xFF); return; }
        o.add(1);
        substitute(0, l, 0, l.length, o);
    }

    private static void encodeDiff(byte[] l, byte[] r, Buf o) {
        o.n = 0;
        if (blank(l)) { o.add(0xFF); return; }
        o.add(0);
        int end = l.length;
        while (end > 0 && l[end - 1] == r[end - 1]) end--;
        int at = 0, edits = 0;
        while (true) {
            int start = at;
            while (at < end && l[at] == r[at]) at++;
            int offset = at - start;
            if (at == end) break;
            if (++edits == 254) { substitute(offset, l, at, end, o); break; }
            int s = substituteLength(l, r, at, end);
            if (s > 0) { substitute(offset, l, at, at + s, o); at += s; }
            else {
                int k = at; while (k < end && l[k] == l[at]) k++;
                int count = k - at - 2;
                o.add(128 | (Math.min(offset, 3) << 5) | Math.min(count, 31));
                overflow(offset - 3, o); overflow(count - 31, o);
                o.add(l[at]);
                at = k;
            }
        }
        o.b[0] = (byte) edits;
    }

    private static int substituteLength(byte[] l, byte[] r, int first, int end) {
        int prev = first, i = first, next = first + 1;
        while (next < end) {
            if (l[i] == r[i] && l[next] == r[next]) return i - first;
            if (l[i] == l[next] && l[i] == l[prev]) return prev - first;
            prev = i; i = next; next++;
        }
        return end - first;
    }

    private static String clean(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < 70; i++) {
            char c = s.charAt(i);
            b.append(c < 32 || c >= 127 || c == '"' || c == '\\' ? ' ' : c);
        }
        return b.length() == 0 ? "PrintPort" : b.toString();
    }
    private static void put(ByteArrayOutputStream o, String s) { byte[] b = ascii(s); o.write(b, 0, b.length); }
    private static byte[] ascii(String s) {
        byte[] b = new byte[s.length()];
        for (int i = 0; i < b.length; i++) b[i] = (byte) s.charAt(i);
        return b;
    }
}
