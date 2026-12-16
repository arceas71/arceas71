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
