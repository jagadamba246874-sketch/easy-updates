package com.parihar.printport;

/** Paper geometry and black/white conversion. No Android classes here. */
final class Layout {
    /** Unprintable strip before the first dot, in points (from the open-source driver). */
    static final double ORIGIN_X = 8, ORIGIN_Y = 16, END_X = 8, END_Y = 8;
    final double DOTS; final boolean fine;

    final String name; final double w, h; final int lineBytes, lines;

    private Layout(String name, double w, double h, boolean fine) {
        this.fine = fine; DOTS = (fine ? 1200 : 600) / 72.0;
        this.name = name; this.w = w; this.h = h;
        lineBytes = ((int) Math.floor((w - ORIGIN_X - END_X) * DOTS) + 7) / 8;
        lines = (int) Math.floor((h - ORIGIN_Y - END_Y) * DOTS);
    }

    static Layout of(String n) { return of(n, false); }
    static Layout of(String n, boolean f) {
        if ("LETTER".equals(n)) return new Layout(n, 612, 792, f);
        if ("LEGAL".equals(n)) return new Layout(n, 612, 1008, f);
        if ("A5".equals(n)) return new Layout(n, 420, 595, f);
        return new Layout("A4", 595, 842, f);
    }

    static final double SIDE = 12, END = 17;   // smallest margins the printer can hold, in points

    /** {top, right, bottom, left, exact corner} in points as you hold the page; null = exact PDF size. mm is top, bottom, left, right. */
    static double[] margins(String choice, int[] mm) {
        double k = 72 / 25.4;
        return "page".equals(choice) ? null : "narrow".equals(choice) ? new double[]{36, 36, 36, 36, 0}
            : "custom".equals(choice) ? new double[]{mm[0] * k, mm[3] * k, mm[1] * k, mm[2] * k, 1} : new double[5];
    }

    /**
     * Page units -> printer dots, as {a,c,e, b,d,f}. box is the part of the page to place {l,t,r,b};
     * a null box places the whole page in the middle, a real one starts at the top margin.
     */
    double[] place(double pw, double ph, float[] box, double[] g, boolean turn, boolean backLongEdge) {
        boolean whole = box == null;
        if (g == null && (pw > (turn ? h : w) + 3 || ph > (turn ? w : h) + 3)) g = new double[]{0, 0, 0, 0, 0};     // bigger than the paper: made to fit, never cut
        if (whole) box = new float[]{0, 0, (float) pw, (float) ph};
        double W = turn ? h : w, H = turn ? w : h, minX = turn ? END : SIDE, minY = turn ? SIDE : END;
        double bw = box[2] - box[0], bh = box[3] - box[1], s = 1, x, y;
        if (g == null) { x = (W - bw) / 2; y = (H - bh) / 2; }
        else {
            double t = Math.max(minY, g[0]), r = Math.max(minX, g[1]), b = Math.max(minY, g[2]), l = Math.max(minX, g[3]);
            s = Math.min((W - l - r) / bw, (H - t - b) / bh);
            if (!whole) s = Math.min(s, 2);
            x = g[4] == 1 ? l : l + (W - l - r - bw * s) / 2;
            y = whole ? t + (H - t - b - bh * s) / 2 : t;
        }
        x -= box[0] * s; y -= box[1] * s;
        // a landscape layout is turned a quarter clockwise onto the portrait sheet
        double[] m = turn ? new double[]{0, -s, w - y, s, 0, x} : new double[]{s, 0, x, 0, s, y};
        if (backLongEdge) m = new double[]{-m[0], -m[1], w - m[2], -m[3], -m[4], h - m[5]};
        return new double[]{m[0] * DOTS, m[1] * DOTS, (m[2] - ORIGIN_X) * DOTS,
                            m[3] * DOTS, m[4] * DOTS, (m[5] - ORIGIN_Y) * DOTS};
    }

    // two round dots at 45 degrees per tile: 106 lines per inch; photo pages always use 600 dpi, because a full one at 1200 is more than the printer's 8 MB can hold
    static int[] screen(final int n) {
        final double[] v = new double[n * n]; Integer[] order = new Integer[n * n]; int[] s = new int[n * n];
        for (int i = 0; i < n * n; i++) { double x = i % n + .5, y = i / n + .5; v[i] = Math.rint((Math.cos(2 * Math.PI * (x + y) / n) + Math.cos(2 * Math.PI * (x - y) / n)) * 1e6) / 1e6 + turn(x, y, n, 0); order[i] = i; }
        java.util.Arrays.sort(order, new java.util.Comparator<Integer>() { public int compare(Integer a, Integer b) { return Double.compare(v[b], v[a]); } });
        for (int k = 0; k < n * n; k++) s[order[k]] = (int) ((k + .5) * 256 / (n * n)); return s;
    }
    /** Both dots of a tile grow the same way round, so neighbours never reach for each other. */
    private static double turn(double x, double y, int n, double z) {
        boolean ink = Math.cos(2 * Math.PI * (x + y) / n) + Math.cos(2 * Math.PI * (x - y) / n) > 0; double h = n / 2.0, best = 1e9, a = 0, b = 0; int dot = 0;
        for (int k = 0; k < 2; k++) { double cx = ink ? k * h : h - k * h, cy = k * h, dx = ((x - cx + h) % n + n) % n - h, dy = ((y - cy + h) % n + n) % n - h, d = dx * dx + dy * dy; if (d < best) { best = d; a = dx; b = dy; dot = k; } }
        return ((b + h) * n + a + h) * 1e-7 + dot * 1e-9;
    }
    private static final int[] SCREEN = screen(8), FINE = screen(16), PHOTO = tone(1.35), TEXT = new int[256], TEXT_FINE = new int[256];
    /** How dark a grey really came out on an HL-L2320D at 1200 dpi: {ink laid down, darkness seen}. */
    private static final double[][] SEEN = {{0, 0}, {0.021, 0.09}, {0.052, 0.2}, {0.087, 0.26}, {0.149, 0.35}, {0.201, 0.51}, {0.242, 0.62}, {0.283, 0.72}, {0.36, 0.77}, {0.466, 0.84}, {0.601, 0.94}, {1, 1}};
    /** Toner spreads, so greys are laid down lighter; nearly black stays solid. */
    private static int[] tone(double k) { int[] t = new int[256]; for (int i = 0; i < 256; i++) { double ink = 1 - i / 255.0; t[i] = ink > .95 ? 255 : (int) Math.round(255 * Math.pow(ink, k)); } return t; }
    static {
        for (int i = 0; i < 256; i++) {
            double ink = 1 - i / 255.0, plain = Math.max(0, Math.min(1, (ink - .04) / .84)), less = 1; TEXT[i] = (int) Math.round(255 * plain);
            for (int k = 1; k < SEEN.length; k++) if (ink <= SEEN[k][1]) { less = SEEN[k - 1][0] + (SEEN[k][0] - SEEN[k - 1][0]) * (ink - SEEN[k - 1][1]) / (SEEN[k][1] - SEEN[k - 1][1]); break; }
            TEXT_FINE[i] = ink >= .88 ? 255 : (int) Math.round(255 * (.95 * less + .05 * plain));
        }
    }

    static int grey(int p) { return (((p >> 16) & 255) * 77 + ((p >> 8) & 255) * 151 + (p & 255) * 28) >> 8; }

    /** One row of ARGB pixels to bits, 1 = black. */
    void toBits(int[] px, int offset, int width, int row, boolean text, byte[] out) {
        int n = fine ? 16 : 8, base = row % n * n, c = 0; int[] tone = text ? fine ? TEXT_FINE : TEXT : PHOTO, s = fine ? FINE : SCREEN;
        java.util.Arrays.fill(out, (byte) 0);
        for (int x = 0; x < width; x++) {
            int p = px[offset + x], t = s[base + c]; if (++c == n) c = 0;
            if ((p & 0xFFFFFF) != 0xFFFFFF && tone[grey(p)] > t) out[x >> 3] |= (byte) (0x80 >> (x & 7));
        }
    }

    /** True when a fair part of a small picture of the page has the smooth greys of a photo. */
    static boolean photo(int[] px, int w, int h) {
        final int B = 12; int pics = 0, all = 0;
        for (int by = 0; by + B <= h; by += B) for (int bx = 0; bx + B <= w; bx += B) {
            int mid = 0, bins = 0; for (int y = 0; y < B; y++) for (int x = 0; x < B; x++) { int g = grey(px[(by + y) * w + bx + x]); if (g > 25 && g < 230) { mid++; bins |= 1 << (g >> 3); } }
            all++; if (mid > B * B * .6 && Integer.bitCount(bins) >= 3) pics++;
        }
        return all > 0 && pics > all * .05;
    }
}
