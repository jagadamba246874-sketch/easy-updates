package com.parihar.printport;

import java.io.*;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.Inflater;
import javax.crypto.Cipher;
import javax.crypto.spec.*;

/** Opens a password-protected PDF with its password and writes an unlocked copy. Runs only on the phone. */
final class PdfUnlock {
    private static final class Name { final String s; Name(String s) { this.s = s; } }
    private static final class Raw { final String s; Raw(String s) { this.s = s; } }
    private static final class Ref { final int n, g; Ref(int n, int g) { this.n = n; this.g = g; } }
    private static final class Ind { int n, g; Object v; int from = -1, len; }
    private static final class Entry { final int type; final int a, b; Entry(int t, int a, int b) { type = t; this.a = a; this.b = b; } }

    private final byte[] d; private int p;
    private final TreeMap<Integer, Entry> xref = new TreeMap<Integer, Entry>();
    private Map<String, Object> trailer;
    private byte[] key; private int stm, str; private boolean metaPlain; private int encObj = -1;
    private static final int NONE = 0, RC4 = 1, AES = 2, AES256 = 3;

    private PdfUnlock(byte[] d) { this.d = d; }

    /** False when the password is wrong. */
    static boolean run(File in, File out, String password) throws IOException { return first(in, out, Collections.singletonList(password)) == 0; }

    /** Tries each password on one reading of the file. Gives the place of the one that opened it, or -1. */
    static int first(File in, File out, List<String> passwords) throws IOException {
        byte[] b = new byte[(int) in.length()];
        DataInputStream s = new DataInputStream(new FileInputStream(in));
        try { s.readFully(b); } finally { s.close(); }
        PdfUnlock u = new PdfUnlock(b);
        try {
            u.load();
            int hit = -1; for (int i = 0; i < passwords.size() && hit < 0; i++) if (u.unlock(passwords.get(i))) hit = i;
            if (hit < 0) return -1;
            OutputStream o = new BufferedOutputStream(new FileOutputStream(out), 65536);
            try { u.write(o); } finally { o.close(); }
            return hit;
        } catch (IOException e) { throw e;
        } catch (Exception e) { throw new IOException("Can't unlock this PDF", e); }
    }

    // ---- reading

    private static boolean ws(int c) { return c == 32 || c == 10 || c == 13 || c == 9 || c == 12 || c == 0; }
    private static boolean delim(int c) { return "()<>[]{}/%".indexOf(c) >= 0; }
    private void skip() { while (p < d.length) { if (ws(d[p])) p++; else if (d[p] == '%') while (p < d.length && d[p] != 10 && d[p] != 13) p++; else break; } }
    private boolean at(String s) { if (p + s.length() > d.length) return false; for (int i = 0; i < s.length(); i++) if (d[p + i] != s.charAt(i)) return false; return true; }
    private String word() { int a = p; while (p < d.length && !ws(d[p]) && !delim(d[p])) p++; return latin(d, a, p); }
    private static String latin(byte[] b, int a, int e) { char[] c = new char[e - a]; for (int i = a; i < e; i++) c[i - a] = (char) (b[i] & 255); return new String(c); }
    private static boolean digits(String s) { if (s.isEmpty() || s.length() > 10) return false; for (int i = 0; i < s.length(); i++) if (s.charAt(i) < '0' || s.charAt(i) > '9') return false; return true; }

    private Object parse(int depth) throws IOException {
        if (depth > 200) throw new IOException("Can't open this PDF");
        skip(); if (p >= d.length) throw new IOException("Can't open this PDF");
        int c = d[p];
        if (at("<<")) {
            p += 2; Map<String, Object> m = new LinkedHashMap<String, Object>();
            while (true) { skip(); if (at(">>")) { p += 2; return m; } Object k = parse(depth + 1); if (!(k instanceof Name)) throw new IOException("Can't open this PDF"); m.put(((Name) k).s, parse(depth + 1)); }
        }
        if (c == '[') { p++; List<Object> l = new ArrayList<Object>(); while (true) { skip(); if (at("]")) { p++; return l; } l.add(parse(depth + 1)); } }
        if (c == '/') { p++; return new Name(word()); }
        if (c == '<') {
            p++; ByteArrayOutputStream o = new ByteArrayOutputStream(); int h = -1;
            while (p < d.length && d[p] != '>') { int v = Character.digit(d[p++], 16); if (v < 0) continue; if (h < 0) h = v; else { o.write(h * 16 + v); h = -1; } }
            p++; if (h >= 0) o.write(h * 16); return o.toByteArray();
        }
        if (c == '(') {
            p++; ByteArrayOutputStream o = new ByteArrayOutputStream(); int deep = 1;
            while (p < d.length) {
                int x = d[p++] & 255;
                if (x == '(') deep++; else if (x == ')' && --deep == 0) break;
                if (x == 13) { if (p < d.length && d[p] == 10) p++; x = 10; }
                else if (x == '\\') {
                    x = d[p++] & 255; int k = "nrtbf".indexOf(x);
                    if (k >= 0) x = "\n\r\t\b\f".charAt(k);
                    else if (x >= '0' && x <= '7') { int v = x - '0'; for (int i = 0; i < 2 && d[p] >= '0' && d[p] <= '7'; i++) v = v * 8 + d[p++] - '0'; x = v & 255; }
                    else if (x == 13) { if (d[p] == 10) p++; continue; } else if (x == 10) continue;
                }
                o.write(x);
            }
            return o.toByteArray();
        }
        String w = word();
        if (w.isEmpty()) throw new IOException("Can't open this PDF");
        if (digits(w)) {
            int keep = p; skip(); String g = word();
            if (digits(g)) { skip(); if (at("R") && (p + 1 >= d.length || ws(d[p + 1]) || delim(d[p + 1]))) { p++; return new Ref(Integer.parseInt(w), Integer.parseInt(g)); } }
            p = keep;
        }
        return new Raw(w);
    }

    @SuppressWarnings("unchecked") private static Map<String, Object> map(Object o) { return o instanceof Map ? (Map<String, Object>) o : new HashMap<String, Object>(); }
    private Object get(Object o) throws IOException { if (!(o instanceof Ref)) return o; Entry e = xref.get(((Ref) o).n); return e == null || e.type != 1 ? null : object(e.a).v; }
    private int num(Object o, int or) throws IOException { o = get(o); if (o instanceof Raw) try { return (int) Double.parseDouble(((Raw) o).s); } catch (NumberFormatException e) { } return or; }
    private static String name(Object o) { return o instanceof Name ? ((Name) o).s : ""; }

    private Ind object(int off) throws IOException {
        int keep = p;
        try {
            p = off; Ind r = new Ind(); skip(); String a = word(); skip(); String b = word(); skip();
            if (!digits(a) || !digits(b) || !at("obj")) throw new IOException("Can't open this PDF");
            p += 3; r.n = Integer.parseInt(a); r.g = Integer.parseInt(b); r.v = parse(0); skip();
            if (r.v instanceof Map && at("stream")) {
                p += 6; if (p < d.length && d[p] == 13) p++; if (p < d.length && d[p] == 10) p++;
                r.from = p; int len = num(map(r.v).get("Length"), -1);
                if (len >= 0 && len <= d.length - p) { p = r.from + len; skip2(); if (!at("endstream")) len = -1; } else len = -1;
                if (len < 0) {
                    p = r.from; while (p < d.length && !at("endstream")) p++;
                    int e = p; if (e > r.from && d[e - 1] == 10) e--; if (e > r.from && d[e - 1] == 13) e--; len = e - r.from;
                }
                r.len = len;
            }
            return r;
        } finally { p = keep; }
    }
    private void skip2() { while (p < d.length && ws(d[p])) p++; }

    private void load() throws IOException {
        try {
            int s = d.length - 9; for (p = s; p > 0 && !at("startxref"); p--) { }
            if (p <= 0) throw new IOException("");
            p += 9; skip(); int off = Integer.parseInt(word()); Set<Integer> seen = new HashSet<Integer>();
            while (off >= 0 && seen.add(off)) off = section(off);
            if (trailer == null || !trailer.containsKey("Root")) throw new IOException("");
            Entry root = xref.get(((Ref) trailer.get("Root")).n); if (root == null) throw new IOException("");
            for (Map.Entry<Integer, Entry> e : xref.entrySet()) if (e.getValue().type == 1 && object(e.getValue().a).n != e.getKey()) throw new IOException("");
        } catch (Exception e) { rescan(); }
    }

    private int section(int off) throws IOException {
        p = off; skip();
        if (at("xref")) {
            p += 4;
            while (true) {
                skip(); if (at("trailer")) { p += 7; break; }
                int first = Integer.parseInt(word()); skip(); int n = Integer.parseInt(word());
                for (int i = 0; i < n; i++) { skip(); int a = (int) Long.parseLong(word()); skip(); int g = Integer.parseInt(word()); skip(); String t = word(); put(first + i, new Entry(t.equals("n") ? 1 : 0, a, g)); }
            }
            Map<String, Object> t = map(parse(0)); if (trailer == null) trailer = t;
            int x = num(t.get("XRefStm"), -1); if (x >= 0) section(x);
            return num(t.get("Prev"), -1);
        }
        Ind o = object(off); Map<String, Object> t = map(o.v); if (trailer == null) trailer = t;
        byte[] b = inflate(o, t); List<?> w = (List<?>) t.get("W"), ix = (List<?>) t.get("Index");
        int[] k = {num(w.get(0), 0), num(w.get(1), 0), num(w.get(2), 0)}; int at = 0;
        if (ix == null) ix = Arrays.asList(new Raw("0"), new Raw(String.valueOf(num(t.get("Size"), 0))));
        for (int s = 0; s + 1 < ix.size(); s += 2) for (int i = 0, first = num(ix.get(s), 0), n = num(ix.get(s + 1), 0); i < n && at + k[0] + k[1] + k[2] <= b.length; i++) {
            int[] f = {k[0] == 0 ? 1 : 0, 0, 0};
            for (int q = 0; q < 3; q++) for (int z = 0; z < k[q]; z++) f[q] = f[q] << 8 | b[at++] & 255;
            put(first + i, new Entry(f[0], f[1], f[2]));
        }
        return num(t.get("Prev"), -1);
    }
    private void put(int n, Entry e) { if (!xref.containsKey(n)) xref.put(n, e); }

    /** The index is broken: walk the file and note every object instead. */
    private void rescan() throws IOException {
        Map<String, Object> t = null; xref.clear();
        List<Integer> stms = new ArrayList<Integer>();
        for (int i = 0; i < d.length - 5; i++) {
            if (d[i] == 'o' && d[i + 1] == 'b' && d[i + 2] == 'j' && i > 3 && ws(d[i - 1])) {
                int a = i - 1; while (a > 0 && ws(d[a])) a--; while (a > 0 && d[a] >= '0' && d[a] <= '9') a--; while (a > 0 && ws(d[a])) a--; int e = a; while (a >= 0 && d[a] >= '0' && d[a] <= '9') a--;
                if (a == e) continue;
                try {
                    Ind o = object(a + 1); xref.put(o.n, new Entry(1, a + 1, o.g));
                    String ty = name(map(o.v).get("Type")); if (ty.equals("XRef") && map(o.v).containsKey("Root")) { t = map(o.v); stms.add(a + 1); }
                    if (o.from >= 0) i = o.from + o.len;
                } catch (Exception ignored) { }
            } else if (d[i] == 't') { p = i; if (at("trailer")) { p += 7; try { Map<String, Object> m = map(parse(0)); if (m.containsKey("Root")) t = m; } catch (IOException ignored) { } } }
        }
        if (t == null) throw new IOException("Can't open this PDF");
        trailer = t;
        for (int off : stms) try { section(off); } catch (Exception ignored) { }
        trailer = t;
    }

    private byte[] inflate(Ind o, Map<String, Object> t) throws IOException {
        byte[] b = Arrays.copyOfRange(d, o.from, o.from + o.len); Object f = t.get("Filter"), q = t.get("DecodeParms");
        if (f instanceof List) f = ((List<?>) f).isEmpty() ? null : ((List<?>) f).get(0); if (q instanceof List) q = ((List<?>) q).isEmpty() ? null : ((List<?>) q).get(0);
        if (f == null) return b;
        if (!name(f).equals("FlateDecode")) throw new IOException("");
        Inflater z = new Inflater(); z.setInput(b); ByteArrayOutputStream r = new ByteArrayOutputStream(); byte[] buf = new byte[8192];
        try { int n; while ((n = z.inflate(buf)) > 0) r.write(buf, 0, n); } catch (java.util.zip.DataFormatException e) { throw new IOException(""); } finally { z.end(); }
        b = r.toByteArray(); int pred = num(map(q).get("Predictor"), 1); if (pred < 10) return b;
        int c = num(map(q).get("Columns"), 1); byte[] out = new byte[b.length / (c + 1) * c], up = new byte[c];
        for (int row = 0; row < b.length / (c + 1); row++) {
            int type = b[row * (c + 1)];
            for (int i = 0; i < c; i++) {
                int x = b[row * (c + 1) + 1 + i], l = i > 0 ? out[row * c + i - 1] & 255 : 0, u = up[i] & 255, ul = i > 0 ? up[i - 1] & 255 : 0, add = 0;
                if (type == 1) add = l; else if (type == 2) add = u; else if (type == 3) add = (l + u) / 2;
                else if (type == 4) { int g = l + u - ul, a1 = Math.abs(g - l), a2 = Math.abs(g - u), a3 = Math.abs(g - ul); add = a1 <= a2 && a1 <= a3 ? l : a2 <= a3 ? u : ul; }
                out[row * c + i] = (byte) (x + add);
            }
            System.arraycopy(out, row * c, up, 0, c);
        }
        return out;
    }

    // ---- the lock

    private static final byte[] PAD = new BigInteger("28BF4E5E4E758A4164004E56FFFA01082E2E00B6D0683E802F0CA9FE6453697A", 16).toByteArray();

    private boolean unlock(String pw) throws Exception {
        Object er = trailer.get("Encrypt"); if (er instanceof Ref) encObj = ((Ref) er).n;
        Map<String, Object> e = map(get(er)); if (!name(e.get("Filter")).equals("Standard")) throw new Exception("lock");
        int V = num(e.get("V"), 0), R = num(e.get("R"), 0), bits = num(e.get("Length"), 40);
        byte[] O = (byte[]) get(e.get("O")), U = (byte[]) get(e.get("U")); boolean meta = !(e.get("EncryptMetadata") instanceof Raw && ((Raw) e.get("EncryptMetadata")).s.equals("false"));
        metaPlain = !meta && V >= 4;
        if (V >= 4) { stm = method(e, "StmF"); str = method(e, "StrF"); } else stm = str = RC4;
        if (V == 1) bits = 40; if (V == 4) bits = 128; if (bits < 40) bits *= 8;
        if (R >= 5) {
            byte[] w = pw.getBytes("UTF-8"); if (w.length > 127) w = Arrays.copyOf(w, 127);
            byte[] u48 = Arrays.copyOf(U, 48);
            for (int owner = 0; owner < 2; owner++) {
                byte[] h = owner == 1 ? O : U, x = owner == 1 ? u48 : new byte[0], enc = (byte[]) get(e.get(owner == 1 ? "OE" : "UE"));
                if (Arrays.equals(hash(R, w, Arrays.copyOfRange(h, 32, 40), x), Arrays.copyOf(h, 32))) { key = aes(false, hash(R, w, Arrays.copyOfRange(h, 40, 48), x), new byte[16], Arrays.copyOf(enc, 32), 0, 32); return true; }
            }
            return false;
        }
        byte[] id = new byte[0]; Object ids = get(trailer.get("ID")); if (ids instanceof List && !((List<?>) ids).isEmpty()) id = (byte[]) ((List<?>) ids).get(0);
        long P = 0; Object pr = get(e.get("P")); if (pr instanceof Raw) P = Long.parseLong(((Raw) pr).s);
        byte[] w = pad(pw.getBytes("ISO-8859-1")); int n = bits / 8;
        if (tryUser(w, O, U, P, id, R, n, meta)) return true;
        MessageDigest md = MessageDigest.getInstance("MD5"); byte[] h = md.digest(w); if (R >= 3) for (int i = 0; i < 50; i++) h = md.digest(h);
        byte[] ok = Arrays.copyOf(h, n), u = Arrays.copyOf(O, 32);
        if (R == 2) u = rc4(ok, u, 0, 32); else for (int i = 19; i >= 0; i--) u = rc4(xor(ok, i), u, 0, 32);
        return tryUser(u, O, U, P, id, R, n, meta);
    }
    private static byte[] pad(byte[] w) { byte[] r = new byte[32]; int n = Math.min(32, w.length); System.arraycopy(w, 0, r, 0, n); System.arraycopy(PAD, 0, r, n, 32 - n); return r; }
    private static byte[] xor(byte[] k, int v) { byte[] r = k.clone(); for (int i = 0; i < r.length; i++) r[i] ^= v; return r; }
    private boolean tryUser(byte[] w, byte[] O, byte[] U, long P, byte[] id, int R, int n, boolean meta) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5"); md.update(w); md.update(O, 0, 32); for (int i = 0; i < 4; i++) md.update((byte) (P >> 8 * i)); md.update(id); if (R >= 4 && !meta) md.update(new byte[]{-1, -1, -1, -1});
        byte[] h = md.digest(); if (R >= 3) for (int i = 0; i < 50; i++) h = md.digest(Arrays.copyOf(h, n));
        byte[] k = Arrays.copyOf(h, n), c;
        if (R == 2) c = rc4(k, PAD, 0, 32); else { md.update(PAD); c = md.digest(id); for (int i = 0; i < 20; i++) c = rc4(xor(k, i), c, 0, 16); }
        for (int i = 0; i < (R == 2 ? 32 : 16); i++) if (c[i] != U[i]) return false;
        key = k; return true;
    }
    private int method(Map<String, Object> e, String which) throws Exception {
        String f = name(e.get(which)); if (f.isEmpty() || f.equals("Identity")) return NONE;
        String m = name(map(get(map(get(e.get("CF"))).get(f))).get("CFM")); return m.equals("V2") ? RC4 : m.equals("AESV2") ? AES : m.equals("AESV3") ? AES256 : NONE;
    }
    private static byte[] cat(byte[]... x) { ByteArrayOutputStream o = new ByteArrayOutputStream(); for (byte[] b : x) o.write(b, 0, b.length); return o.toByteArray(); }
    private static byte[] hash(int R, byte[] w, byte[] salt, byte[] u) throws Exception {
        byte[] k = MessageDigest.getInstance("SHA-256").digest(cat(w, salt, u)); if (R == 5) return k;
        for (int i = 0; ; i++) {
            byte[] one = cat(w, k, u), all = new byte[one.length * 64]; for (int j = 0; j < 64; j++) System.arraycopy(one, 0, all, j * one.length, one.length);
            byte[] e = aes(true, Arrays.copyOf(k, 16), Arrays.copyOfRange(k, 16, 32), all, 0, all.length); int m = 0; for (int j = 0; j < 16; j++) m += e[j] & 255;
            k = MessageDigest.getInstance(m % 3 == 0 ? "SHA-256" : m % 3 == 1 ? "SHA-384" : "SHA-512").digest(e);
            if (i >= 63 && (e[e.length - 1] & 255) <= i - 31) return Arrays.copyOf(k, 32);
        }
    }
    private static byte[] aes(boolean enc, byte[] k, byte[] iv, byte[] b, int from, int len) throws Exception {
        Cipher c = Cipher.getInstance("AES/CBC/NoPadding"); c.init(enc ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, new SecretKeySpec(k, "AES"), new IvParameterSpec(iv)); return c.doFinal(b, from, len);
    }
    private static byte[] rc4(byte[] k, byte[] b, int from, int len) {
        int[] s = new int[256]; for (int i = 0; i < 256; i++) s[i] = i; for (int i = 0, j = 0; i < 256; i++) { j = (j + s[i] + (k[i % k.length] & 255)) & 255; int t = s[i]; s[i] = s[j]; s[j] = t; }
        byte[] r = new byte[len]; for (int n = 0, i = 0, j = 0; n < len; n++) { i = (i + 1) & 255; j = (j + s[i]) & 255; int t = s[i]; s[i] = s[j]; s[j] = t; r[n] = (byte) (b[from + n] ^ s[(s[i] + s[j]) & 255]); }
        return r;
    }
    private byte[] open(int how, int n, int g, byte[] b, int from, int len) throws Exception {
        if (how == NONE) return Arrays.copyOfRange(b, from, from + len);
        byte[] k = key;
        if (how != AES256) {
            MessageDigest md = MessageDigest.getInstance("MD5"); md.update(key); md.update(new byte[]{(byte) n, (byte) (n >> 8), (byte) (n >> 16), (byte) g, (byte) (g >> 8)});
            if (how == AES) md.update(new byte[]{0x73, 0x41, 0x6C, 0x54}); k = Arrays.copyOf(md.digest(), Math.min(16, key.length + 5));
        }
        if (how == RC4) return rc4(k, b, from, len);
        if (len < 32) return new byte[0];
        byte[] r = aes(false, k, Arrays.copyOfRange(b, from, from + 16), b, from + 16, (len - 16) / 16 * 16); int q = r[r.length - 1];
        return q > 0 && q <= 16 ? Arrays.copyOf(r, r.length - q) : r;
    }

    // ---- writing

    private static void ascii(ByteArrayOutputStream o, String s) { for (int i = 0; i < s.length(); i++) o.write(s.charAt(i)); }
    private void put(ByteArrayOutputStream o, Object v, int n, int g, boolean locked) throws Exception {
        if (v instanceof Map) { ascii(o, "<<"); for (Map.Entry<String, Object> e : map(v).entrySet()) { ascii(o, "/" + e.getKey() + " "); put(o, e.getValue(), n, g, locked); } ascii(o, ">>"); }
        else if (v instanceof List) { ascii(o, "["); for (Object x : (List<?>) v) { put(o, x, n, g, locked); ascii(o, " "); } ascii(o, "]"); }
        else if (v instanceof Name) ascii(o, "/" + ((Name) v).s + " ");
        else if (v instanceof Ref) ascii(o, ((Ref) v).n + " " + ((Ref) v).g + " R ");
        else if (v instanceof Raw) ascii(o, ((Raw) v).s + " ");
        else { byte[] b = (byte[]) v; if (locked) b = open(str, n, g, b, 0, b.length); ascii(o, "<"); for (byte x : b) { o.write("0123456789abcdef".charAt(x >> 4 & 15)); o.write("0123456789abcdef".charAt(x & 15)); } ascii(o, ">"); }
    }

    private void write(OutputStream f) throws Exception {
        long pos = 0; TreeMap<Integer, long[]> at = new TreeMap<Integer, long[]>(); byte[] head = "%PDF-1.7\n%\u00e2\u00e3\u00cf\u00d3\n".getBytes("ISO-8859-1"); f.write(head); pos += head.length; int top = 0;
        for (Map.Entry<Integer, Entry> x : xref.entrySet()) {
            int n = x.getKey(); Entry e = x.getValue(); top = Math.max(top, n);
            if (e.type == 2) { at.put(n, new long[]{2, e.a, e.b}); continue; }
            if (e.type != 1 || n == encObj) continue;
            Ind i; try { i = object(e.a); } catch (IOException bad) { continue; }
            String ty = name(map(i.v).get("Type")); if (i.from >= 0 && ty.equals("XRef")) continue;
            ByteArrayOutputStream o = new ByteArrayOutputStream(); ascii(o, n + " " + i.g + " obj\n"); byte[] body = null;
            if (i.from >= 0) {
                Object fl = map(i.v).get("Filter"); if (fl instanceof List && !((List<?>) fl).isEmpty()) fl = ((List<?>) fl).get(0);
                boolean plain = name(fl).equals("Crypt") || metaPlain && ty.equals("Metadata");
                body = open(plain ? NONE : stm, n, i.g, d, i.from, i.len); map(i.v).put("Length", new Raw(String.valueOf(body.length)));
            }
            put(o, i.v, n, i.g, true);
            if (body != null) { ascii(o, "\nstream\n"); o.write(body, 0, body.length); ascii(o, "\nendstream"); }
            ascii(o, "\nendobj\n"); at.put(n, new long[]{1, pos, i.g}); o.writeTo(f); pos += o.size();
        }
        int me = top + 1; at.put(me, new long[]{1, pos, 0}); ByteArrayOutputStream t = new ByteArrayOutputStream(); StringBuilder ix = new StringBuilder("0 1 "); t.write(new byte[]{0, 0, 0, 0, 0, -1, -1});
        for (Map.Entry<Integer, long[]> e : at.entrySet()) { long[] v = e.getValue(); if (e.getKey() == 0) continue; ix.append(e.getKey()).append(" 1 "); t.write((int) v[0]); for (int s = 24; s >= 0; s -= 8) t.write((int) (v[1] >> s)); t.write((int) v[2] >> 8); t.write((int) v[2]); }
        ByteArrayOutputStream o = new ByteArrayOutputStream(); ascii(o, me + " 0 obj\n<</Type/XRef/Size " + (me + 1) + "/W[1 4 2]/Index[" + ix + "]/Length " + t.size() + "/Root "); put(o, trailer.get("Root"), 0, 0, false);
        if (trailer.get("Info") instanceof Ref) { ascii(o, "/Info "); put(o, trailer.get("Info"), 0, 0, false); }
        ascii(o, ">>\nstream\n"); t.writeTo(o); ascii(o, "\nendstream\nendobj\nstartxref\n" + pos + "\n%%EOF\n"); o.writeTo(f);
    }
}
