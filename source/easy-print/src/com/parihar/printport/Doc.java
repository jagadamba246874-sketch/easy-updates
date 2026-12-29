package com.parihar.printport;

import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.*;

/** One or more PDFs and pictures, seen as a single run of pages. */
final class Doc implements Closeable {
    static final class Problem extends IOException { Problem(String m) { super(m); } }
    static final class Locked extends IOException { }

    private static final class Page { File file; boolean pdf; int index; float w, h; int turn; }

    final String name; File dir; private float[][] boxes; private final List<Page> pages = new ArrayList<Page>();
    private File openFile; private PdfRenderer pdf; private ParcelFileDescriptor fd;
    private Page bmpPage; private Bitmap bmp;

    Doc(String name) { this.name = name; }

    private final List<File> parts = new ArrayList<File>(); private final Map<File, File> locks = new HashMap<File, File>();   // unlocked copy -> the locked file it came from
    void unlocked(File open, File locked) { locks.put(open, locked); }
    boolean sealed() { return !locks.isEmpty(); }
    List<File> originals() { List<File> l = new ArrayList<File>(); for (File f : parts) l.add(locks.containsKey(f) ? locks.get(f) : f); return l; }

    int count() { return pages.size(); }
    float width(int i) { return pages.get(i).w; }
    float height(int i) { return pages.get(i).h; }
    boolean isPhoto(int i) { return !pages.get(i).pdf; }
    boolean onlyPhotos() { for (Page p : pages) if (p.pdf) return false; return true; }

    synchronized void add(File f) throws IOException {
        byte[] head = new byte[1024]; int n;
        InputStream in = new FileInputStream(f);
        try { n = in.read(head); } finally { in.close(); }
        boolean isPdf = n > 4 && new String(head, 0, n, "ISO-8859-1").contains("%PDF-");
        if (isPdf) {
            try { openPdf(f); }
            catch (SecurityException e) { throw new Locked(); }
            catch (IOException e) { throw new Problem("Can't open this PDF"); }
            for (int i = 0; i < pdf.getPageCount(); i++) {
                PdfRenderer.Page pp = pdf.openPage(i);
                Page p = new Page(); p.file = f; p.pdf = true; p.index = i; p.w = pp.getWidth(); p.h = pp.getHeight();
                pp.close(); pages.add(p);
            }
            parts.add(f);
            return;
        }
        BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0) throw new Problem("File type not supported");
        Page p = new Page(); p.file = f; p.w = o.outWidth; p.h = o.outHeight;
        try {
            int e = new ExifInterface(f.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
            p.turn = e == 6 ? 90 : e == 3 ? 180 : e == 8 ? 270 : 0;
        } catch (IOException ignored) { }
        if (p.turn % 180 != 0) { float t = p.w; p.w = p.h; p.h = t; }
        pages.add(p); parts.add(f);
    }

    private void openPdf(File f) throws IOException {
        if (f.equals(openFile)) return;
        closePdf();
        ParcelFileDescriptor d = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        try { pdf = new PdfRenderer(d); } catch (IOException e) { d.close(); throw e; } catch (RuntimeException e) { d.close(); throw e; }
        fd = d; openFile = f;
    }
    private void closePdf() {
        if (pdf != null) { try { pdf.close(); } catch (RuntimeException ignored) { } pdf = null; }
        fd = null; openFile = null;
    }

    /** Draws page i through m (page units to bitmap pixels). */
    synchronized void draw(int i, Bitmap to, Matrix m, boolean forPrint) throws IOException {
        Page p = pages.get(i);
        if (p.pdf) {
            openPdf(p.file);
            PdfRenderer.Page pp = pdf.openPage(p.index);
            try { pp.render(to, null, m, forPrint ? PdfRenderer.Page.RENDER_MODE_FOR_PRINT : PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); }
            finally { pp.close(); }
            return;
        }
        int want = forPrint ? 4400 : 1000;
        if (bmpPage != p || bmp == null || (forPrint && bmp.getDensity() != 2)) {
            if (bmp != null) { bmp.recycle(); bmp = null; }
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = 1;
            while (Math.max(p.w, p.h) / o.inSampleSize > want) o.inSampleSize *= 2;
            bmp = BitmapFactory.decodeFile(p.file.getPath(), o);
            if (bmp == null) throw new Problem("Can't open this photo");
            bmp.setDensity(forPrint ? 2 : 1); bmpPage = p;
        }
        Matrix k = new Matrix();
        k.postTranslate(-bmp.getWidth() / 2f, -bmp.getHeight() / 2f);
        k.postRotate(p.turn);
        boolean side = p.turn % 180 != 0;
        float bw = side ? bmp.getHeight() : bmp.getWidth(), bh = side ? bmp.getWidth() : bmp.getHeight();
        k.postScale(p.w / bw, p.h / bh); k.postTranslate(p.w / 2, p.h / 2); k.postConcat(m);
        Canvas c = new Canvas(to); c.setDensity(Bitmap.DENSITY_NONE);
        int keep = bmp.getDensity(); bmp.setDensity(Bitmap.DENSITY_NONE);
        c.drawBitmap(bmp, k, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        bmp.setDensity(keep);
    }

    /** Where the ink is on each page {l,t,r,b}; null for an empty page. Photos count as full. */
    float[][] boxes() throws IOException {
        if (boxes != null) return boxes;
        float[][] all = new float[count()][];
        for (int i = 0; i < all.length; i++) {
            float w = width(i), h = height(i);
            if (isPhoto(i)) { all[i] = new float[]{0, 0, w, h}; continue; }
            float s = 420 / Math.max(w, h); int bw = Math.max(1, Math.round(w * s)), bh = Math.max(1, Math.round(h * s));
            Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888); b.eraseColor(Color.WHITE);
            Matrix m = new Matrix(); m.setScale(bw / w, bh / h); draw(i, b, m, false);
            int[] px = new int[bw * bh]; b.getPixels(px, 0, bw, 0, 0, bw, bh); b.recycle();
            int l = bw, t = bh, r = -1, e = -1;
            for (int y = 0; y < bh; y++) for (int x = 0; x < bw; x++) {
                int p = px[y * bw + x];
                if (((p >> 16) & 255) < 246 || ((p >> 8) & 255) < 246 || (p & 255) < 246) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > e) e = y; }
            }
            if (r >= 0) all[i] = new float[]{Math.max(0, (l - 1) * w / bw), Math.max(0, (t - 1) * h / bh), Math.min(w, (r + 2) * w / bw), Math.min(h, (e + 2) * h / bh)};
        }
        return boxes = all;
    }

    /** One shared box per page shape, so the text is the same size on every printed page. */
    float[][] sharedBoxes(int[] chosen) throws IOException {
        float[][] b = boxes(), out = new float[count()][];
        Map<String, float[]> by = new HashMap<String, float[]>();
        for (int i : chosen) {
            if (isPhoto(i)) { out[i] = b[i]; continue; }
            String k = Math.round(width(i)) + "x" + Math.round(height(i)); float[] u = by.get(k);
            if (u == null) by.put(k, u = new float[]{width(i), height(i), 0, 0});
            out[i] = u;
            if (b[i] != null) { u[0] = Math.min(u[0], b[i][0]); u[1] = Math.min(u[1], b[i][1]); u[2] = Math.max(u[2], b[i][2]); u[3] = Math.max(u[3], b[i][3]); }
        }
        for (int i : chosen) if (out[i][2] - out[i][0] < 9 || out[i][3] - out[i][1] < 9) out[i] = new float[]{0, 0, width(i), height(i)};
        return out;
    }

    synchronized byte[] thumb(int i, int wide) throws IOException {
        Page p = pages.get(i); float s = Math.min(wide / p.w, wide * 1.6f / p.h);
        Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(p.w * s)), Math.max(1, Math.round(p.h * s)), Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.WHITE);
        Matrix m = new Matrix(); m.setScale(s, s); draw(i, b, m, false);
        ByteArrayOutputStream o = new ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 85, o); b.recycle();
        return o.toByteArray();
    }

    public synchronized void close() {
        closePdf(); if (bmp != null) { bmp.recycle(); bmp = null; } bmpPage = null;
    }

    // ---- bringing files in

    static Doc copyOf(Context c, List<Uri> uris, List<File> files) throws IOException {
        ContentResolver r = c.getContentResolver();
        String first = uris.isEmpty() ? null : title(r, uris.get(0));
        Doc d = new Doc(uris.size() > 1 ? uris.size() + " files" : first == null ? "Document" : first);
        d.dir = freshDir(c, "open");
        for (int i = 0; i < uris.size(); i++) {
            File f = new File(d.dir, i + ".bin");
            InputStream in;
            try { in = r.openInputStream(uris.get(i)); }
            catch (SecurityException e) { throw new Problem("No access to this file"); }
            catch (FileNotFoundException e) { throw new Problem("File not found"); }
            if (in == null) throw new Problem("Can't open this file");
            copy(in, f); files.add(f);
        }
        return d;
    }

    /** Closes and removes the app's own copies. */
    void discard() {
        close(); File[] fs = dir == null ? null : dir.listFiles();
        if (fs != null) for (File f : fs) f.delete();
        if (dir != null) dir.delete();
    }

    static void copy(InputStream in, File f) throws IOException {
        OutputStream o = new FileOutputStream(f);
        try { byte[] b = new byte[65536]; int n; while ((n = in.read(b)) > 0) o.write(b, 0, n); }
        finally { o.close(); in.close(); }
    }

    static synchronized File freshDir(Context c, String kind) {
        // the two newest are kept, because a page may still be printing from the previous one
        File root = new File(c.getCacheDir(), kind); root.mkdirs();
        File[] old = root.listFiles();
        if (old != null) {
            Arrays.sort(old);
            for (int i = 0; i < old.length - 2; i++) { File[] fs = old[i].listFiles(); if (fs != null) for (File f : fs) f.delete(); old[i].delete(); }
        }
        File d = new File(root, String.valueOf(System.currentTimeMillis())); d.mkdirs(); return d;
    }

    private static String title(ContentResolver r, Uri u) {
        Cursor q = null;
        try {
            q = r.query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (q != null && q.moveToFirst() && q.getString(0) != null) return q.getString(0);
        } catch (RuntimeException ignored) { } finally { if (q != null) q.close(); }
        return u.getLastPathSegment();
    }
}
