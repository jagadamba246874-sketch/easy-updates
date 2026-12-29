package com.parihar.printport;

import android.os.*;
import android.print.*;
import android.printservice.*;
import android.printservice.PrintJob;
import java.io.*;
import java.util.*;

/** Puts the printer in Android's own Print menu, for every app. */
public class PrintPortService extends PrintService {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Set<PrintJobId> stopped = Collections.synchronizedSet(new HashSet<PrintJobId>());

    private PrinterInfo info() {
        PrinterId id = generatePrinterId("brother");
        PrintAttributes.MediaSize a4 = PrintAttributes.MediaSize.ISO_A4;
        PrinterCapabilitiesInfo caps = new PrinterCapabilitiesInfo.Builder(id)
            .addMediaSize(a4, true).addMediaSize(PrintAttributes.MediaSize.ISO_A5, false)
            .addMediaSize(PrintAttributes.MediaSize.NA_LETTER, false).addMediaSize(PrintAttributes.MediaSize.NA_LEGAL, false)
            .addResolution(new PrintAttributes.Resolution("r600", "600 dpi", 600, 600), true)
            .setColorModes(PrintAttributes.COLOR_MODE_MONOCHROME, PrintAttributes.COLOR_MODE_MONOCHROME)
            .setDuplexModes(PrintAttributes.DUPLEX_MODE_NONE | PrintAttributes.DUPLEX_MODE_LONG_EDGE | PrintAttributes.DUPLEX_MODE_SHORT_EDGE, PrintAttributes.DUPLEX_MODE_NONE)
            .setMinMargins(new PrintAttributes.Margins(167, 236, 167, 167)).build();
        return new PrinterInfo.Builder(id, Printer.name(this), PrinterInfo.STATUS_IDLE)
            .setDescription("Easy Print").setCapabilities(caps).build();
    }

    @Override protected PrinterDiscoverySession onCreatePrinterDiscoverySession() {
        return new PrinterDiscoverySession() {
            private void show() { addPrinters(Collections.singletonList(info())); }
            @Override public void onStartPrinterDiscovery(List<PrinterId> priority) { show(); }
            @Override public void onStopPrinterDiscovery() { }
            @Override public void onValidatePrinters(List<PrinterId> ids) { show(); }
            @Override public void onStartPrinterStateTracking(PrinterId id) { show(); }
            @Override public void onStopPrinterStateTracking(PrinterId id) { }
            @Override public void onDestroy() { }
        };
    }

    @Override protected void onRequestCancelPrintJob(PrintJob job) {
        stopped.add(job.getId());
        if (job.isQueued()) job.cancel();
    }

    @Override protected void onPrintJobQueued(final PrintJob job) {
        final PrintJobId id = job.getId();
        final PrintJobInfo ji = job.getInfo();
        final PrintAttributes at = ji.getAttributes();
        final Printer.Options o = new Printer.Options();
        o.name = job.getDocument().getInfo().getName();
        if (o.name == null) o.name = "Android";
        o.copies = Math.max(1, ji.getCopies());
        PrintAttributes.MediaSize ms = at.getMediaSize();
        String mid = ms == null ? "" : ms.asPortrait().getId();
        o.paper = mid.equals(PrintAttributes.MediaSize.NA_LETTER.getId()) ? "LETTER" : mid.equals(PrintAttributes.MediaSize.NA_LEGAL.getId()) ? "LEGAL"
            : mid.equals(PrintAttributes.MediaSize.ISO_A5.getId()) ? "A5" : "A4";
        o.duplex = at.getDuplexMode() == PrintAttributes.DUPLEX_MODE_LONG_EDGE || at.getDuplexMode() == PrintAttributes.DUPLEX_MODE_SHORT_EDGE;
        o.longEdge = at.getDuplexMode() != PrintAttributes.DUPLEX_MODE_SHORT_EDGE;
        o.margin = "page";                              // Android has already laid the pages out for this paper
        try { org.json.JSONObject q = new org.json.JSONObject(Printer.prefs(this).getString("options", "{}")); o.quality = q.optString("q", "auto"); o.fine = q.optInt("dpi", 600) == 1200; } catch (org.json.JSONException ignored) { }
        if ("auto".equals(o.quality) && job.getDocument().getInfo().getContentType() == PrintDocumentInfo.CONTENT_TYPE_PHOTO) o.quality = "photo";
        o.economy = Printer.prefs(this).getBoolean("economy", false);
        final ParcelFileDescriptor data = job.getDocument().getData();
        if (data == null) { job.fail("Nothing to print"); return; }
        job.start();
        new Thread("print") { @Override public void run() {
            String error = null; Doc d = null; Printer.ACTIVE.incrementAndGet();
            try {
                File f = new File(Doc.freshDir(PrintPortService.this, "system"), "job.pdf");
                Doc.copy(new ParcelFileDescriptor.AutoCloseInputStream(data), f);
                d = new Doc(o.name); d.dir = f.getParentFile(); d.add(f);
                o.pages = new int[d.count()]; for (int i = 0; i < o.pages.length; i++) o.pages[i] = i;
                Printer.print(PrintPortService.this, Printer.of(d), o, new Printer.Listener() {
                    public void step(String s, int done, int total) { }
                    public boolean cancelled() { return stopped.contains(id); }
                });
                if (!stopped.contains(id)) { Recents.add(PrintPortService.this, d, o); MainActivity.printed(); }
            } catch (Throwable e) { error = e instanceof IOException && e.getMessage() != null ? e.getMessage() : "Couldn't print"; }
            finally { if (d != null) d.discard(); Printer.ACTIVE.decrementAndGet(); }
            final String err = error;
            ui.post(new Runnable() { public void run() {
                if (stopped.remove(id)) job.cancel(); else if (err != null) job.fail(err.equals("nowifi") ? "Wi-Fi is off" : err.equals("wifi") ? "Printer not found" : err); else job.complete();
            } });
        } }.start();
    }
}
