package com.parihar.printport;

import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import org.json.JSONObject;

/** Fetches a newer copy of this app and hands it to Android, which only accepts one signed with the same key. */
final class Updater {
    static final String HOME = "https://raw.githubusercontent.com/jagadamba246874-sketch/easy-updates/main/";
    static final String DONE = "com.parihar.printport.UPDATED";

    private static HttpURLConnection open(String u) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection(); c.setConnectTimeout(8000); c.setReadTimeout(20000); c.setUseCaches(false); return c;
    }
    private static byte[] all(InputStream i, int max) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[16384]; int n;
        try { while ((n = i.read(b)) > 0) { o.write(b, 0, n); if (o.size() > max) throw new IOException("size"); } } finally { i.close(); } return o.toByteArray();
    }
    /** The newer version's details, or null when this is the newest. */
    static JSONObject look(int now) throws Exception {
        HttpURLConnection c = open(HOME + "easy-print.json?t=" + System.currentTimeMillis());
        try { if (c.getResponseCode() == 404) return null; if (c.getResponseCode() != 200) throw new IOException("net"); return newer(new String(all(c.getInputStream(), 20000), "UTF-8"), now); } finally { c.disconnect(); }
    }
    static JSONObject newer(String s, int now) throws Exception {
        JSONObject j = new JSONObject(s); if (!j.getString("file").matches("[A-Za-z0-9.\\-/]+") || j.getString("file").contains("..") || !j.getString("sha").matches("[0-9a-f]{64}")) throw new IOException("list");
        return j.getInt("code") > now ? j : null;
    }
    static File fetch(Context x, JSONObject j) throws Exception {
        File f = new File(x.getCacheDir(), "update.apk"); HttpURLConnection c = open(HOME + j.getString("file")); byte[] b;
        try { if (c.getResponseCode() != 200) throw new IOException("net"); b = all(c.getInputStream(), 60000000); } finally { c.disconnect(); }
        StringBuilder h = new StringBuilder(); for (byte v : MessageDigest.getInstance("SHA-256").digest(b)) h.append(String.format("%02x", v)); if (!h.toString().equals(j.getString("sha"))) throw new IOException("sha");
        FileOutputStream o = new FileOutputStream(f); try { o.write(b); } finally { o.close(); } return f;
    }
    static boolean allowed(Context x) { if (Build.VERSION.SDK_INT < 26) return true; try { return (Boolean) x.getPackageManager().getClass().getMethod("canRequestPackageInstalls").invoke(x.getPackageManager()); } catch (Exception e) { return true; } }
    static Intent allow(Context x) { return new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES", Uri.parse("package:" + x.getPackageName())); }
    static void install(Context x, File f) throws Exception {
        PackageInstaller p = x.getPackageManager().getPackageInstaller(); PackageInstaller.SessionParams a = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL); a.setAppPackageName(x.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) try { a.getClass().getMethod("setRequireUserAction", int.class).invoke(a, 2); } catch (Exception ignored) { }   // 2 = not required
        PackageInstaller.Session s = p.openSession(p.createSession(a));
        try {
            OutputStream o = s.openWrite("app", 0, f.length()); InputStream i = new FileInputStream(f); byte[] b = new byte[65536]; int n; try { while ((n = i.read(b)) > 0) o.write(b, 0, n); s.fsync(o); } finally { i.close(); o.close(); }
            s.commit(PendingIntent.getBroadcast(x, 1, new Intent(x, UpdateReceiver.class).setAction(DONE), PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0)).getIntentSender());
        } finally { s.close(); }
    }
}
