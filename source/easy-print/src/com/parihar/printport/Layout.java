package com.parihar.printport;

/** Paper geometry and black/white conversion. No Android classes here. */
final class Layout {
    /** Unprintable strip before the first dot, in points (from the open-source driver). */
    static final double ORIGIN_X = 8, ORIGIN_Y = 16, END_X = 8, END_Y = 8;
    static final double DOTS = 600 / 72.0;

    final String name; final double w, h; final int lineBytes, lines;

    private Layout(String name, double w, double h) {
        this.name = name; this.w = w; this.h = h;
        lineBytes = ((int) Math.floor((w - ORIGIN_X - END_X) * DOTS) + 7) / 8;
        lines = (int) Math.floor((h - ORIGIN_Y - END_Y) * DOTS);
    }

    static Layout of(String n) {
        if ("LETTER".equals(n)) return new Layout(n, 612, 792);
        if ("LEGAL".equals(n)) return new Layout(n, 612, 1008);
        if ("A5".equals(n)) return new Layout(n, 420, 595);
        return new Layout("A4", 595, 842);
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

    // 8x8 screen with two round dots at 45 degrees: about 106 lines per inch, steady on a laser
    private static final int[] SCREEN = new int[64];
    static {
        final double[] v = new double[64];
        Integer[] order = new Integer[64];
        for (int i = 0; i < 64; i++) {
            double x = (i & 7) + .5, y = (i >> 3) + .5;
            v[i] = Math.cos(2 * Math.PI * (x + y) / 8) + Math.cos(2 * Math.PI * (x - y) / 8) + i * 1e-6;
            order[i] = i;
        }
        java.util.Arrays.sort(order, new java.util.Comparator<Integer>() {
            public int compare(Integer a, Integer b) { return Double.compare(v[b], v[a]); }
        });
        for (int k = 0; k < 64; k++) SCREEN[order[k]] = (int) ((k + .5) * 256 / 64);
    }
    private static final int[] PHOTO = new int[256], TEXT = new int[256];
    static {
        for (int i = 0; i < 256; i++) {
            double ink = 1 - i / 255.0;
            PHOTO[i] = (int) Math.round(255 * Math.pow(ink, 1.35));      // toner spreads, so lay down less
            double t = (ink - .04) / .84;                                  // text: darker, crisper edges
            TEXT[i] = (int) Math.round(255 * Math.max(0, Math.min(1, t)));
        }
    }

    /** One row of ARGB pixels to bits, 1 = black. */
    static void toBits(int[] px, int offset, int width, int row, boolean text, byte[] out) {
        int[] tone = text ? TEXT : PHOTO;
        int base = (row & 7) << 3;
        java.util.Arrays.fill(out, (byte) 0);
        for (int x = 0; x < width; x++) {
            int p = px[offset + x];
            if ((p & 0xFFFFFF) == 0xFFFFFF) continue;
            int g = (((p >> 16) & 255) * 77 + ((p >> 8) & 255) * 151 + (p & 255) * 28) >> 8;
            if (tone[g] > SCREEN[base | (x & 7)]) out[x >> 3] |= (byte) (0x80 >> (x & 7));
        }
    }
}
