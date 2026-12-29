package com.parihar.printport;

import android.content.Context;
import java.io.*;
import java.security.*;
import java.util.*;
import org.json.*;

/** What has been printed, each with the app's own copy so it can be printed again. The original files are never touched. */
final class Recents {
    static int most = 60; static long room = 300L * 1024 * 1024;

    private static File root(File base) { File f = new File(base, "recents"); f.mkdirs(); return f; }
    private static File at(File base, String id) { return id != null && id.matches("[0-9a-f]{20}") ? new File(root(base), id) : null; }

    static void add(Context c, Doc d, Printer.Options o) {
        try {
            byte[] pic = null;
            if (!d.sealed()) try { pic = d.thumb(o.pages[0], 200); } catch (IOException ignored) { }
            JSONObject p = new JSONObject().put("t", System.currentTimeMillis()).put("pages", range(o.pages, d.count())).put("n", o.pages.length).put("copies", o.copies).put("both", o.duplex).put("paper", o.paper);
            add(c.getFilesDir(), d.name, d.originals(), d.sealed(), pic, p);
        } catch (Throwable ignored) { }           // the page is already on paper; only the history entry is lost
    }

    /** The same file printed again joins its first entry. A PDF with a password stays locked and has no picture. */
    static synchronized void add(File base, String name, List<File> files, boolean locked, byte[] pic, JSONObject print) throws Exception {
        if (files.isEmpty()) return;
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        for (File f : files) { InputStream in = new FileInputStream(f); try { byte[] b = new byte[65536]; int n; while ((n = in.read(b)) > 0) md.update(b, 0, n); } finally { in.close(); } }
        StringBuilder h = new StringBuilder(); byte[] sum = md.digest(); for (int i = 0; i < 10; i++) h.append(String.format("%02x", sum[i]));
        File dir = at(base, h.toString()); JSONObject j = info(dir);
        if (j == null) {
            wipe(dir); File tmp = new File(root(base), "new"); wipe(tmp); tmp.mkdirs();
            for (int i = 0; i < files.size(); i++) Doc.copy(new FileInputStream(files.get(i)), new File(tmp, i + ".bin"));
            if (pic != null) write(new File(tmp, "pic.jpg"), pic);
            if (!tmp.renameTo(dir)) { wipe(tmp); return; }
            j = new JSONObject().put("id", h.toString()).put("files", files.size()).put("locked", locked).put("prints", new JSONArray());
        }
        JSONArray was = j.getJSONArray("prints"), now = new JSONArray().put(print); for (int i = 0; i < was.length() && i < 19; i++) now.put(was.get(i));
        save(dir, j.put("name", name).put("prints", now));
        long sum2 = 0; int k = 0; for (JSONObject e : all(base)) { File f = at(base, e.getString("id")); sum2 += size(f); if (k++ > 0 && (k > most || sum2 > room)) wipe(f); }
    }

    private static void save(File dir, JSONObject j) throws IOException {
        File t = new File(dir, "info.tmp"); write(t, j.toString().getBytes("UTF-8")); if (!t.renameTo(new File(dir, "info.json"))) throw new IOException("save");
    }
    private static void write(File f, byte[] b) throws IOException { OutputStream o = new FileOutputStream(f); try { o.write(b); } finally { o.close(); } }
    private static byte[] read(File f) throws IOException {
        DataInputStream in = new DataInputStream(new FileInputStream(f)); try { byte[] b = new byte[(int) f.length()]; in.readFully(b); return b; } finally { in.close(); }
    }
    private static JSONObject info(File dir) { try { return new JSONObject(new String(read(new File(dir, "info.json")), "UTF-8")); } catch (Exception e) { return null; } }
    private static long when(JSONObject j) { return j.optJSONArray("prints").optJSONObject(0).optLong("t"); }

    /** Newest first. */
    static synchronized List<JSONObject> all(File base) {
        List<JSONObject> l = new ArrayList<JSONObject>(); File[] fs = root(base).listFiles();
        if (fs != null) for (File f : fs) { JSONObject j = info(f); if (j != null && j.optJSONArray("prints") != null && j.optJSONArray("prints").length() > 0) l.add(j); }
        Collections.sort(l, new Comparator<JSONObject>() { public int compare(JSONObject a, JSONObject b) { return Long.compare(when(b), when(a)); } }); return l;
    }
    static byte[] pic(Context c, String id) throws IOException { File d = at(c.getFilesDir(), id); if (d == null) throw new FileNotFoundException(); return read(new File(d, "pic.jpg")); }

    /** Fresh working copies of an entry, ready to open. */
    static synchronized Doc open(Context c, String id, List<File> files) throws IOException {
        File d = at(c.getFilesDir(), id); JSONObject j = d == null ? null : info(d); if (j == null) throw new Doc.Problem("File not found");
        Doc doc = new Doc(j.optString("name", "Document")); doc.dir = Doc.freshDir(c, "open");
        for (int i = 0; i < j.optInt("files"); i++) { File f = new File(doc.dir, i + ".bin"); Doc.copy(new FileInputStream(new File(d, i + ".bin")), f); files.add(f); }
        return doc;
    }

    static synchronized void remove(File base, String id) { File d = at(base, id); if (d != null) wipe(d); }
    static synchronized void clear(File base) { wipe(new File(base, "recents")); }
    /** The working copies the app leaves behind. */
    static final String[] WORK = {"open", "system", "spool", "update.apk"};
    static synchronized void clearWork(File cache) { for (String s : WORK) wipe(new File(cache, s)); }
    static synchronized long used(File base, File cache) { long n = size(new File(base, "recents")); for (String s : WORK) n += size(new File(cache, s)); return n; }

    private static long size(File f) { if (f.isFile()) return f.length(); long n = 0; File[] l = f.listFiles(); if (l != null) for (File x : l) n += size(x); return n; }
    private static void wipe(File f) { File[] l = f.listFiles(); if (l != null) for (File x : l) wipe(x); f.delete(); }

    /** "1-3, 5", or nothing when every page was printed. */
    static String range(int[] p, int count) {
        if (p.length == count) return "";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < p.length; i++) { int a = i; while (i + 1 < p.length && p[i + 1] == p[i] + 1) i++; s.append(s.length() > 0 ? ", " : "").append(p[a] + 1); if (i > a) s.append("-").append(p[i] + 1); }
        return s.toString();
    }
}
