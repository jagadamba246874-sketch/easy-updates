package com.parihar.printport;

import android.content.*;
import android.graphics.*;
import android.net.*;
import java.io.*;
import java.net.*;
import java.util.*;

/** Finds the router's print server and sends it pages. */
final class Printer {
    static final class Options {
        String paper = "A4", margin = "fit", orient = "auto"; int[] mm = {10, 10, 10, 10}; String quality = "auto"; boolean fine, economy, duplex, longEdge = true;
        int copies = 1; int[] pages; String name = "PrintPort";
    }
    interface Source { void draw(int page, Bitmap to, Matrix m) throws IOException; float width(int p); float height(int p); boolean photo(int p); float[][] boxes(int[] pages) throws IOException; }
    interface Listener { void step(String state, int done, int total); boolean cancelled(); }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("printer", 0); }
    static String host(Context c) { return prefs(c).getString("host", "192.168.0.1"); }
    static int port(Context c) { return prefs(c).getInt("port", 9100); }

    private static Network wifi(Context c) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities k = cm.getNetworkCapabilities(n);
            if (k != null && k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !k.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return n;
        }
        return null;
    }

    /** Uses the Wi-Fi itself, so mobile data or a VPN can't take the job elsewhere. */
    private static Socket connect(Context c, int timeout) throws IOException {
        Network n = wifi(c);
        if (n == null) throw new Doc.Problem("nowifi");
        Socket s = n.getSocketFactory().createSocket();
        try { s.connect(new InetSocketAddress(host(c), port(c)), timeout); }
        catch (IOException e) {
            try { s.close(); } catch (IOException ignored) { }
            throw new Doc.Problem("wifi");
        }
        return s;
    }

    static String probe(Context c) {
        if (wifi(c) == null) return "nowifi";
        try { Socket s = connect(c, 3000); try { ask(c, s); } finally { s.close(); } return "ready"; } catch (IOException e) { return "missing"; }
    }

    private static android.content.SharedPreferences names(Context c) { return c.getSharedPreferences("names", 0); }
    /** What the printer calls itself. */
    static String name(Context c) { return names(c).getString(host(c) + ":" + port(c), "Printer"); }

    /** Asks the printer for its own name once per address. Some print servers never answer, which is fine. */
    private static void ask(Context c, Socket s) {
        String key = host(c) + ":" + port(c); if (names(c).contains(key)) return;
        try {
            s.getOutputStream().write("\u001b%-12345X@PJL\r\n@PJL INFO ID\r\n\u001b%-12345X".getBytes("US-ASCII")); s.getOutputStream().flush(); s.setSoTimeout(1200);
            StringBuilder b = new StringBuilder(); byte[] buf = new byte[256];
            for (int n; b.length() < 400 && (n = s.getInputStream().read(buf)) > 0; ) { b.append(new String(buf, 0, n, "ISO-8859-1")); String id = id(b.toString()); if (id != null) { names(c).edit().putString(key, id).apply(); return; } }
        } catch (IOException ignored) { }
    }
    static String id(String s) { java.util.regex.Matcher m = java.util.regex.Pattern.compile("INFO ID\\s+\"?([^\"\r\n\f]{2,60})\"?\\s*[\r\n\f]").matcher(s); return m.find() ? m.group(1).trim() : null; }

    private static final Object ONE_AT_A_TIME = new Object();
    static final java.util.concurrent.atomic.AtomicInteger ACTIVE = new java.util.concurrent.atomic.AtomicInteger();   // jobs whose working files must stay

    static void print(Context c, Source src, Options o, Listener l) throws IOException {
        l.step("connecting", 0, 0);
        synchronized (ONE_AT_A_TIME) { send(c, src, o, l); }
    }

    private static void send(Context c, Source src, Options o, Listener l) throws IOException {
        float[][] boxes = "fit".equals(o.margin) || "page".equals(o.margin) ? null : src.boxes(o.pages);
        int n = o.pages.length, total = n * o.copies;
        File dir = Doc.freshDir(c, "spool");
        Socket s = connect(c, 6000);
        try {
            s.setTcpNoDelay(true);
            OutputStream out = new BufferedOutputStream(s.getOutputStream(), 65536);
            out.write(BrotherJob.begin(o.name));
            int done = 0;
            boolean stop = false;
            // each sheet is finished on the phone first, so a slow page never leaves the printer half fed; the resolution can change between sheets
            int per = o.duplex ? 2 : 1; boolean[] fine = new boolean[(n + per - 1) / per]; Boolean set = null;
            for (int copy = 0; copy < o.copies && !stop; copy++) {
                for (int sheet = 0; sheet < fine.length && !stop; sheet++) {
                    int from = sheet * per, to = Math.min(n, from + per);
                    if (copy == 0) {
                        l.step("printing", done, total);
                        fine[sheet] = o.fine; for (int i = from; i < to && fine[sheet]; i++) fine[sheet] = isText(src, o.pages[i], o);
                        if (fine[sheet]) for (int i = from; i < to && fine[sheet]; i++) if (make(src, o, boxes, i, true, dir) > HEAVY) fine[sheet] = false;
                        if (!fine[sheet]) for (int i = from; i < to; i++) make(src, o, boxes, i, false, dir);
                    }
                    if (l.cancelled()) { stop = true; break; }
                    if (set == null || set != fine[sheet]) { out.write(BrotherJob.header(o.paper, o.duplex, o.economy, fine[sheet])); set = fine[sheet]; }
                    for (int i = from; i < to; i++) { l.step("printing", done, total); sendFile(new File(dir, i + ".page"), out); out.flush(); done++; }
                    // an odd last page would otherwise share its sheet with the next copy
                    if (o.duplex && to - from == 1 && copy < o.copies - 1) blank(Layout.of(o.paper, fine[sheet]), out);
                }
            }
            out.write(BrotherJob.end(o.name)); out.flush();
            l.step("finishing", done, total);
            s.shutdownOutput();
            s.setSoTimeout(4000);
            try { InputStream in = s.getInputStream(); byte[] b = new byte[256]; while (in.read(b) >= 0) { } } catch (IOException ignored) { }
        } catch (Doc.Problem e) { throw e;
        } catch (IOException e) { throw new IOException("Connection lost", e);
        } finally {
            try { s.close(); } catch (IOException ignored) { }
            File[] fs = dir.listFiles(); if (fs != null) for (File f : fs) f.delete();
        }
    }

    private static long make(Source src, Options o, float[][] boxes, int i, boolean fine, File dir) throws IOException {
        File f = new File(dir, i + ".page"); OutputStream fo = new BufferedOutputStream(new FileOutputStream(f), 65536);
        try { render(src, o.pages[i], boxes == null ? null : boxes[o.pages[i]], Layout.of(o.paper, fine), o, o.duplex && o.longEdge && i % 2 == 1, fo, isText(src, o.pages[i], o)); } finally { fo.close(); }
        return f.length();
    }

    private static void sendFile(File f, OutputStream out) throws IOException {
        InputStream in = new FileInputStream(f);
        try { byte[] b = new byte[65536]; int k; while ((k = in.read(b)) > 0) out.write(b, 0, k); } finally { in.close(); }
    }

    private static void blank(Layout lay, OutputStream out) throws IOException {
        BrotherJob.page(out, lay.lines, lay.lineBytes, new BrotherJob.Rows() { public void next(byte[] line) { Arrays.fill(line, (byte) 0); } });
    }

    private static void render(final Source src, final int page, float[] box, final Layout lay, final Options o, boolean back, OutputStream out, final boolean text) throws IOException {
        final int W = lay.lineBytes * 8, BAND = 512;
        final double[] m = lay.place(src.width(page), src.height(page), box, Layout.margins(src.photo(page) && "page".equals(o.margin) ? "fit" : o.margin, o.mm), "auto".equals(o.orient) ? src.width(page) > src.height(page) : "wide".equals(o.orient), back);
        final Bitmap b = Bitmap.createBitmap(W, BAND, Bitmap.Config.ARGB_8888);
        final int[] px = new int[W * 32];
        try {
            BrotherJob.page(out, lay.lines, lay.lineBytes, new BrotherJob.Rows() {
                int y = 0;
                public void next(byte[] line) throws IOException {
                    int in = y % BAND;
                    if (in == 0) {
                        b.eraseColor(Color.WHITE);
                        Matrix k = new Matrix();
                        k.setValues(new float[]{(float) m[0], (float) m[1], (float) m[2], (float) m[3], (float) m[4], (float) (m[5] - y), 0, 0, 1});
                        src.draw(page, b, k);
                    }
                    if (in % 32 == 0) b.getPixels(px, 0, W, 0, in, W, 32);
                    lay.toBits(px, (in % 32) * W, W, y, text, line);
                    y++;
                }
            });
        } finally { b.recycle(); }
    }

    /** A 1200 dpi page bigger than this is printed at 600 instead. */
    private static final long HEAVY = 2000000;
    private static boolean isText(Source src, int page, Options o) throws IOException { return "auto".equals(o.quality) ? !(src.photo(page) || looksLikePhoto(src, page)) : "text".equals(o.quality); }
    private static boolean looksLikePhoto(Source src, int page) throws IOException {
        float k = 700 / Math.max(src.width(page), src.height(page)); int w = Math.max(12, Math.round(src.width(page) * k)), h = Math.max(12, Math.round(src.height(page) * k)); Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try { b.eraseColor(Color.WHITE); Matrix m = new Matrix(); m.setScale(k, k); src.draw(page, b, m); int[] px = new int[w * h]; b.getPixels(px, 0, w, 0, 0, w, h); return Layout.photo(px, w, h); } finally { b.recycle(); }
    }

    static Source of(final Doc d) {
        return new Source() {
            public void draw(int p, Bitmap to, Matrix m) throws IOException { d.draw(p, to, m, true); }
            public float width(int p) { return d.width(p); }
            public float height(int p) { return d.height(p); }
            public boolean photo(int p) { return d.isPhoto(p); }
            public float[][] boxes(int[] pages) throws IOException { return d.sharedBoxes(pages); }
        };
    }
}
