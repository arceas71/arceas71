package in.arceas.titaniumnoir;

/** Separates a logo's symbol from its background. Plain Java so it can be tested off-device. */
public final class Symbol {
    private Symbol() {}

    /** Share of pixels that are clearly visible. */
    public static float coverage(int[] px) {
        int n = 0;
        for (int p : px) if ((p >>> 24) > 96) n++;
        return n / (float) px.length;
    }

    /** True when the shape is little more than a filled square or circle, so a flat fill would hide the logo. */
    public static boolean solid(int[] px, int size) {
        int n = 0, l = size, t = size, r = -1, b = -1;
        for (int i = 0; i < px.length; i++) {
            if ((px[i] >>> 24) <= 96) continue;
            int x = i % size, y = i / size;
            n++;
            l = Math.min(l, x); r = Math.max(r, x); t = Math.min(t, y); b = Math.max(b, y);
        }
        return n > 0 && n > 0.72f * (r - l + 1) * (b - t + 1);
    }

    /** The artwork recoloured in titanium by brightness, cut to the mask, so its detail stays visible. */
    public static int[] relief(int[] art, int[] mask) {
        int size = (int) Math.sqrt(art.length);
        double[] back = rim(art, size);
        int[] ramp = {0x131922, 0x4E627B, 0x8B9BAF, 0xD2DEED};
        int lo = 255, hi = 0;
        for (int i = 0; i < art.length; i++) {
            if ((mask[i] >>> 24) <= 96) continue;
            int y = tone(art[i], back);
            lo = Math.min(lo, y); hi = Math.max(hi, y);
        }
        int[] out = new int[art.length];
        for (int i = 0; i < art.length; i++) {
            float v = hi - lo < 12 ? 2f : Math.max(0, Math.min(1, (tone(art[i], back) - lo) / (float) (hi - lo))) * 3;
            int k = Math.min(2, (int) v);
            float f = v - k;
            int c = 0;
            for (int shift = 0; shift <= 16; shift += 8) {
                int a = (ramp[k] >> shift) & 255, z = (ramp[k + 1] >> shift) & 255;
                c |= Math.round(a + (z - a) * f) << shift;
            }
            out[i] = (mask[i] & 0xFF000000) | c;
        }
        return out;
    }

    private static int tone(int p, double[] back) {
        if (back == null) return luma(p);
        double dr = ((p >> 16) & 255) - back[0], dg = ((p >> 8) & 255) - back[1], db = (p & 255) - back[2];
        return (int) Math.sqrt(dr * dr + dg * dg + db * db);
    }

    /** Average colour around the rim, or null when the rim is transparent. */
    private static double[] rim(int[] px, int size) {
        double r = 0, g = 0, b = 0;
        int n = 0, lo = size / 16, hi = size - 1 - lo;
        for (int i = lo; i <= hi; i++) {
            for (int p : new int[]{px[lo * size + i], px[hi * size + i], px[i * size + lo], px[i * size + hi]}) {
                if ((p >>> 24) < 128) continue;
                r += (p >> 16) & 255; g += (p >> 8) & 255; b += p & 255; n++;
            }
        }
        return n < (hi - lo) ? null : new double[]{r / n, g / n, b / n};
    }

    private static int luma(int p) {
        return (((p >> 16) & 255) * 54 + ((p >> 8) & 255) * 183 + (p & 255) * 19) >> 8;
    }

    /** Alpha mask of whatever differs from the colour around the icon's rim; null if nothing usable. */
    public static int[] fromArt(int[] px, int size) {
        long r = 0, g = 0, b = 0, n = 0;
        int lo = size / 10, hi = size - 1 - lo;
        for (int i = lo; i <= hi; i++) {
            int[] rim = {px[lo * size + i], px[hi * size + i], px[i * size + lo], px[i * size + hi]};
            for (int p : rim) {
                if ((p >>> 24) < 128) continue;
                r += (p >> 16) & 255; g += (p >> 8) & 255; b += p & 255; n++;
            }
        }
        int[] out = new int[px.length];
        for (int i = 0; i < px.length; i++) {
            int p = px[i], a = p >>> 24;
            if (n > 0) {
                double dr = ((p >> 16) & 255) - r / (double) n;
                double dg = ((p >> 8) & 255) - g / (double) n;
                double db = (p & 255) - b / (double) n;
                double d = Math.sqrt(dr * dr + dg * dg + db * db);
                a = (int) (a * Math.max(0, Math.min(1, (d - 40) / 50)));
            }
            out[i] = a << 24 | 0xFFFFFF;
        }
        float c = coverage(out);
        return c > 0.03f && c < 0.7f ? out : null;
    }
}
