package com.parihar.printport;

import android.app.Activity;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import java.io.*;
import java.util.*;
import org.json.*;

public class MainActivity extends Activity {
    private static final String HOME = "https://printport.app/";
    private static final int PICK = 7;
    private static MainActivity live;
    private static volatile Doc doc; private static volatile int docId;
    private static volatile boolean busy, cancel;
    private static JSONObject lastJob;
    private static Doc half; private static List<File> files; private static int at;   // a file waiting for its password
    private static Vault vault; private static String keep; private static boolean trying;   // saved passwords; one to save once a code exists; code given for this file

    private WebView web; private boolean loaded; private final List<String> waiting = new ArrayList<String>();
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); live = this;
        if (vault == null) vault = new Vault(new SafeBox(this));
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int bg = dark ? Color.BLACK : Color.rgb(242, 242, 247);
        Window w = getWindow(); w.setStatusBarColor(bg); w.setNavigationBarColor(bg);
        if (!dark) w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | (Build.VERSION.SDK_INT >= 26 ? 0x10 : 0));
        web = new WebView(this); web.setBackgroundColor(bg); web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        WebSettings s = web.getSettings(); s.setJavaScriptEnabled(true); s.setAllowFileAccess(false); s.setAllowContentAccess(false); s.setTextZoom(100);
        web.setVerticalScrollBarEnabled(false);
        web.addJavascriptInterface(new Bridge(), "Native");
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) { return serve(r.getUrl()); }
            @Override public boolean shouldOverrideUrlLoading(WebView v, String url) { return !url.startsWith(HOME); }
        });
        setContentView(web); web.loadUrl(HOME + "index.html");
        if (b == null) take(getIntent());
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); take(i); }
    @Override protected void onResume() { super.onResume(); live = this; call("resumed", null); if (asked) { asked = false; if (Updater.allowed(this)) install(); } }
    @Override protected void onStop() { super.onStop(); if (vault.isOpen() && !trying) { vault.lock(); call("shutVault", null); } }
    @Override protected void onDestroy() { if (live == this) live = null; web.destroy(); super.onDestroy(); }

    @Override public void onBackPressed() {
        if (!loaded) { super.onBackPressed(); return; }
        web.evaluateJavascript("App.back()", new ValueCallback<String>() { public void onReceiveValue(String v) { if (!"true".equals(v)) moveTaskToBack(true); } });
    }

    /** Everything the page asks for comes from inside the app; nothing goes to the internet. */
    private WebResourceResponse serve(Uri u) {
        try {
            String p = u.getPath();
            if (HOME.contains(String.valueOf(u.getHost())) && p != null) {
                if (p.startsWith("/page/")) {
                    Doc d = doc; int i = Integer.parseInt(u.getLastPathSegment());
                    if (d != null && i < d.count()) return new WebResourceResponse("image/jpeg", null, new ByteArrayInputStream(d.thumb(i, 760)));
                } else if (p.startsWith("/recent/")) return new WebResourceResponse("image/jpeg", null, new ByteArrayInputStream(Recents.pic(this, u.getLastPathSegment())));
                else if (p.equals("/index.html")) return new WebResourceResponse("text/html", "utf-8", getAssets().open("index.html"));
            }
        } catch (Exception ignored) { } catch (OutOfMemoryError ignored) { }
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
    }

    private void call(final String fn, final Object arg) {
        ui.post(new Runnable() { public void run() {
            String js = "App." + fn + "(" + (arg == null ? "" : arg.toString().replace("\u2028", " ").replace("\u2029", " ")) + ")";
            if (loaded) web.evaluateJavascript(js, null); else waiting.add(js);
        } });
    }
    private static void tell(String fn, Object arg) { MainActivity a = live; if (a != null) a.call(fn, arg); }

    // ---- files

    @SuppressWarnings("unchecked")
    private void take(Intent i) {
        if (i == null || i.getAction() == null) return;
        List<Uri> us = new ArrayList<Uri>();
        if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) us.add(i.getData());
        else if (Intent.ACTION_SEND.equals(i.getAction())) { Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM); if (u != null) us.add(u); }
        else if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) { List<Uri> l = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM); if (l != null) us.addAll(l); }
        if (!us.isEmpty()) open(us);
    }

    private void open(List<Uri> us) { open(us, null); }
    private void open(final List<Uri> us, final String recent) {
        if (busy) { call("problem", JSONObject.quote("Still printing")); return; }
        keep = null; trying = false; vault.lock(); call("opening", null);
        new Thread("open") { @Override public void run() {
            try {
                synchronized (MainActivity.class) {
                    if (half != null) half.discard();
                    half = null; files = new ArrayList<File>(); at = 0;
                    half = recent != null ? Recents.open(MainActivity.this, recent, files) : Doc.copyOf(MainActivity.this, us, files);
                }
                build(false, -1);
            } catch (Throwable e) { failed(e); tell("problem", JSONObject.quote(e instanceof IOException && e.getMessage() != null ? e.getMessage() : "Can't open this file")); }
        } }.start();
    }

    /** Adds the copied files one by one, pausing when one needs a password. */
    private static void build(boolean wrong, int tried) throws Exception {
        synchronized (MainActivity.class) {
            Doc d = half; if (d == null) return;
            while (at < files.size()) {
                try { d.add(files.get(at)); at++; tried = -1; wrong = false; }
                catch (Doc.Locked e) {
                    if (trying && tried < 0 && !wrong) { List<String> all = vault.all(); int hit = swap(all); if (hit < 0) tried = all.size(); else vault.worked(all.get(hit)); continue; }
                    tell("locked", new JSONObject().put("name", d.name).put("wrong", wrong).put("saved", trying ? 0 : vault.size()).put("tried", Math.max(0, tried))); return;
                }
            }
            half = null; trying = false; vault.lock();
            if (d.count() == 0) throw new Doc.Problem("This file is empty");
            Doc old = doc; doc = d; docId++; if (old != null) old.discard();
        }
        final Doc d = doc; final int id = docId;
        tell("opened", describe()); if (keep != null) tell("newCode", null);
        try {
            float[][] b = d.boxes(); JSONArray a = new JSONArray();
            for (float[] x : b) a.put(x == null ? JSONObject.NULL : new JSONArray().put(Math.round(x[0])).put(Math.round(x[1])).put(Math.round(x[2])).put(Math.round(x[3])));
            if (doc == d) tell("boxes", new JSONObject().put("id", id).put("list", a));
        } catch (Exception ignored) { }        // only the margin preview is lost
    }

    private static void failed(Throwable e) { trying = false; keep = null; vault.lock(); }

    /** Tries passwords on the waiting file and swaps in the unlocked copy. */
    private static int swap(List<String> passwords) throws IOException {
        File f = files.get(at), out = new File(f.getParentFile(), at + "-open.bin");
        int hit = passwords.isEmpty() ? -1 : PdfUnlock.first(f, out, passwords);
        if (hit >= 0) { half.unlocked(out, f); files.set(at, out); }
        return hit;
    }

    private static JSONObject describe() throws JSONException {
        Doc d = doc; if (d == null) return null;
        JSONArray sizes = new JSONArray();
        for (int i = 0; i < d.count(); i++) sizes.put(new JSONArray().put(Math.round(d.width(i))).put(Math.round(d.height(i))));
        return new JSONObject().put("id", docId).put("name", d.name).put("sizes", sizes).put("photos", d.onlyPhotos());
    }

    @Override protected void onActivityResult(int code, int result, Intent i) {
        if (code != PICK) return; if (result != RESULT_OK || i == null) return;
        List<Uri> us = new ArrayList<Uri>();
        if (i.getClipData() != null) for (int k = 0; k < i.getClipData().getItemCount(); k++) us.add(i.getClipData().getItemAt(k).getUri());
        else if (i.getData() != null) us.add(i.getData());
        if (!us.isEmpty()) open(us);
    }

    // ---- printing

    private void job(final Doc d, final Printer.Options o, final boolean keep) {
        final Printer.Source src = Printer.of(d);
        synchronized (MainActivity.class) { if (busy) return; busy = true; cancel = false; }
        ui.post(new Runnable() { public void run() { getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); } });
        final Context app = getApplicationContext();
        final PowerManager.WakeLock lock = ((PowerManager) app.getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "printport:job");
        lock.acquire(30 * 60 * 1000L);
        new Thread("print") { @Override public void run() {
            String error = null;
            try {
                Printer.print(app, src, o, new Printer.Listener() {
                    public void step(String s, int done, int total) { report(s, done, total, null); }
                    public boolean cancelled() { return cancel; }
                });
                if (!cancel && keep) Recents.add(app, d, o);
            } catch (OutOfMemoryError e) { error = "Not enough memory"; }
            catch (Throwable e) { error = e instanceof IOException && e.getMessage() != null ? e.getMessage() : "Couldn't print"; }
            finally { if (!keep) d.discard(); busy = false; if (lock.isHeld()) lock.release(); }
            report(error != null ? "error" : cancel ? "stopped" : "done", 0, 0, error);
            ui.post(new Runnable() { public void run() { MainActivity a = live; if (a != null) a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); } });
        } }.start();
    }
    static void printed() { tell("recents", null); }
    private static void report(String s, int done, int total, String msg) {
        try { lastJob = new JSONObject().put("state", s).put("done", done).put("total", total).put("message", msg == null ? "" : msg); tell("job", lastJob); }
        catch (JSONException ignored) { }
    }

    private static volatile JSONObject next; private static volatile boolean updating; private boolean asked;
    static void updated(boolean ok) { updating = false; MainActivity a = live; if (a != null && !ok) a.call("update", "{\"v\":" + JSONObject.quote(next == null ? "" : next.optString("v")) + ",\"state\":\"new\"}"); }
    private void look() {
        new Thread("look") { @Override public void run() {
            try { next = Updater.look(getPackageManager().getPackageInfo(getPackageName(), 0).versionCode); call("update", next == null ? "{\"state\":\"ok\"}" : "{\"v\":" + JSONObject.quote(next.optString("v")) + ",\"state\":\"new\"}"); }
            catch (Exception e) { call("update", "{\"state\":\"off\"}"); }
        } }.start();
    }
    private void install() {
        final JSONObject j = next; if (j == null || updating || busy) return;
        if (!Updater.allowed(this)) { asked = true; try { startActivity(Updater.allow(this)); } catch (RuntimeException e) { asked = false; } return; }
        updating = true; call("update", "{\"v\":" + JSONObject.quote(j.optString("v")) + ",\"state\":\"busy\"}");
        new Thread("install") { @Override public void run() { try { Updater.install(MainActivity.this, Updater.fetch(MainActivity.this, j)); } catch (Exception e) { updated(false); } } }.start();
    }

    private String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    private final class Bridge {
        @JavascriptInterface public String start() {
            try {
                JSONObject j = new JSONObject().put("host", Printer.host(MainActivity.this)).put("port", Printer.port(MainActivity.this)).put("version", version())
                    .put("options", Printer.prefs(MainActivity.this).getString("options", ""));
                j.put("printer", Printer.name(MainActivity.this)); j.put("vault", new JSONObject().put("n", vault.size()).put("code", vault.hasCode()));
                if (doc != null) j.put("doc", describe());
                if (busy && lastJob != null) j.put("job", lastJob);
                ui.post(new Runnable() { public void run() { loaded = true; for (String s : waiting) web.evaluateJavascript(s, null); waiting.clear(); } });
                return j.toString();
            } catch (JSONException e) { return "{}"; }
        }
        @JavascriptInterface public void pick(final boolean photos) {
            ui.post(new Runnable() { public void run() {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(photos ? "image/*" : "application/pdf").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                try { startActivityForResult(i, PICK); } catch (ActivityNotFoundException e) { call("problem", JSONObject.quote("No file picker")); }
            } });
        }
        /** A typed password. It is kept only when asked. */
        @JavascriptInterface public void unlock(final String password, final boolean save) {
            new Thread("unlock") { @Override public void run() {
                try {
                    synchronized (MainActivity.class) {
                        if (half == null) return;
                        if (swap(Collections.singletonList(password)) < 0) { build(true, -1); return; }
                        if (save) { if (vault.hasCode()) vault.add(password); else keep = password; }
                    }
                    build(false, -1);
                } catch (OutOfMemoryError e) { failed(e); tell("problem", JSONObject.quote("Not enough memory"));
                } catch (Throwable e) { failed(e); tell("problem", JSONObject.quote(e instanceof IOException && e.getMessage() != null ? e.getMessage() : "Can't open this PDF")); }
            } }.start();
        }
        /** The code was right: run every saved password on the waiting file. */
        @JavascriptInterface public void trySaved() {
            if (!vault.isOpen()) return; trying = true;
            new Thread("saved") { @Override public void run() {
                try { build(false, -1); }
                catch (OutOfMemoryError e) { failed(e); tell("problem", JSONObject.quote("Not enough memory")); }
                catch (Throwable e) { failed(e); tell("problem", JSONObject.quote(e instanceof IOException && e.getMessage() != null ? e.getMessage() : "Can't open this PDF")); }
            } }.start();
        }
        @JavascriptInterface public String code(String c) {
            boolean ok = false; try { if (c.matches("[0-9]{4}")) ok = vault.enter(c); } catch (Exception ignored) { }
            return "{\"ok\":" + ok + "}";
        }
        @JavascriptInterface public boolean setCode(String c) {
            try { boolean ok = vault.setCode(c); if (ok && keep != null) { vault.add(keep); keep = null; vault.lock(); } return ok; } catch (Exception e) { return false; }
        }
        @JavascriptInterface public void dropKeep() { keep = null; }
        @JavascriptInterface public boolean hasCode() { return vault.hasCode(); }
        @JavascriptInterface public int saved() { return vault.size(); }
        @JavascriptInterface public String reveal(int i) { return vault.show(i); }
        @JavascriptInterface public boolean addSaved(String pw) { try { return vault.isOpen() && vault.add(pw); } catch (Exception e) { return false; } }
        @JavascriptInterface public void removeSaved(int i) { try { vault.remove(i); } catch (Exception ignored) { } }
        @JavascriptInterface public void wipeSaved() { try { vault.wipe(); } catch (Exception ignored) { } }
        @JavascriptInterface public void lockSaved() { vault.lock(); }
        /** Keeps the password list out of screenshots and the recent apps screen. */
        @JavascriptInterface public void hide(final boolean on) {
            ui.post(new Runnable() { public void run() { if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE); else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE); } });
        }
        @JavascriptInterface public void giveUp() { synchronized (MainActivity.class) { failed(null); if (half != null) half.discard(); half = null; } }
        @JavascriptInterface public void closeDoc() { synchronized (MainActivity.class) { if (busy || doc == null) return; doc.discard(); doc = null; } }
        @JavascriptInterface public void probe() {
            new Thread("probe") { @Override public void run() { if (busy) return; String s = Printer.probe(MainActivity.this); tell("named", JSONObject.quote(Printer.name(MainActivity.this))); tell("status", JSONObject.quote(s)); } }.start();
        }
        @JavascriptInterface public boolean setPrinter(String host, int port) {
            if (!host.matches("[A-Za-z0-9.\\-]{1,80}") || port < 1 || port > 65535) return false;
            Printer.prefs(MainActivity.this).edit().putString("host", host).putInt("port", port).apply(); return true;
        }
        @JavascriptInterface public void remember(String options, boolean economy) {
            Printer.prefs(MainActivity.this).edit().putString("options", options).putBoolean("economy", economy).apply();
        }
        @JavascriptInterface public void print(String json) {
            try {
                Doc d = doc; JSONObject j = new JSONObject(json); if (d == null) return;
                Printer.Options o = new Printer.Options();
                JSONArray p = j.getJSONArray("pages"); o.pages = new int[p.length()];
                for (int i = 0; i < o.pages.length; i++) { o.pages[i] = p.getInt(i); if (o.pages[i] < 0 || o.pages[i] >= d.count()) return; }
                if (o.pages.length == 0) return;
                o.name = d.name; o.copies = Math.max(1, Math.min(99, j.getInt("copies")));
                o.duplex = j.getBoolean("duplex"); o.longEdge = j.getBoolean("longEdge");
                o.margin = j.getString("margin"); o.orient = j.getString("orient"); JSONArray g = j.getJSONArray("mm"); for (int i = 0; i < 4; i++) o.mm[i] = Math.max(5, Math.min(60, g.getInt(i))); o.quality = j.optString("q", "auto"); o.fine = j.optInt("dpi", 600) == 1200; o.economy = j.getBoolean("economy"); o.paper = j.getString("paper");
                // Book turns like a page, Upwards like a notepad. A wide page lies sideways on the sheet, so its long edge is its top.
                boolean wide = "auto".equals(o.orient) ? d.width(o.pages[0]) > d.height(o.pages[0]) : "wide".equals(o.orient);
                if (wide) o.longEdge = !o.longEdge;
                job(d, o, true);
            } catch (JSONException e) { call("problem", JSONObject.quote("Couldn't print")); }
        }
        @JavascriptInterface public void test() {
            try {
                Doc d = new Doc("1200 dpi test"); d.dir = Doc.freshDir(MainActivity.this, "system"); File f = new File(d.dir, "test.pdf"); Doc.copy(getAssets().open("test.pdf"), f); d.add(f);
                Printer.Options o = new Printer.Options(); o.name = d.name; o.margin = "page"; o.fine = true; o.pages = new int[]{0, 1}; job(d, o, false);
            } catch (IOException e) { call("problem", JSONObject.quote("Couldn't print")); }
        }
        @JavascriptInterface public String recents() { return new JSONArray(Recents.all(getFilesDir())).toString(); }
        @JavascriptInterface public String used() { long n = Recents.used(getFilesDir(), getCacheDir()); return n < 1048576 ? Math.max(1, n / 1024) + " KB" : n / 1048576 + " MB"; }
        @JavascriptInterface public void again(final String id) { ui.post(new Runnable() { public void run() { open(null, id); } }); }
        @JavascriptInterface public void forget(String id) { Recents.remove(getFilesDir(), id); }
        @JavascriptInterface public void clearRecents() { Recents.clear(getFilesDir()); synchronized (MainActivity.class) { if (!busy && doc == null && half == null && !updating && Printer.ACTIVE.get() == 0) Recents.clearWork(getCacheDir()); } }
        @JavascriptInterface public void cancel() { cancel = true; }
        @JavascriptInterface public void openWifi() {
            ui.post(new Runnable() { public void run() { try { startActivity(new Intent("android.settings.WIFI_SETTINGS")); } catch (RuntimeException ignored) { } } });
        }
        @JavascriptInterface public void look() { MainActivity.this.look(); }
        @JavascriptInterface public void update() { ui.post(new Runnable() { public void run() { install(); } }); }
        @JavascriptInterface public void tick() {
            ui.post(new Runnable() { public void run() { web.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); } });
        }
    }
}
