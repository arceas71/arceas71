package in.arceas.titaniumnoir;

import java.util.Arrays;

/**
 * Turns any app icon into a Titanium Noir tile. Plain Java working on ARGB pixels, so the exact code
 * that runs on the phone can also be run and looked at on a computer (see test/Sheet.java).
 */
public final class Render {
    private Render() {}

    /** Change this whenever the look changes, so icons saved on the phone are drawn again. */
    public static final int VERSION = 7;

    /**
     * The looks a tile can have. The first three are plain titanium in three brightnesses: black and quiet
     * (0), one in between (1), or lifted so the plates read as gunmetal and the logos as bright silver (2).
     * ANODIZED gives every app a plate in its own deep jewel colour, like anodized titanium, with a silver
     * logo raised on it. ORIGINAL keeps the app's own colours and only gives them the same shape and edge.
     */
    public static final int DEEP = 0, BALANCED = 1, BRIGHT = 2, ANODIZED = 3, ORIGINAL = 4, LEVELS = 5;

    /** What a tile looks like unless asked otherwise. */
    public static final int STANDARD = ANODIZED;

    private static final float CORNER = .22f;

    /**
     * @param s     width and height of the tile
     * @param art   the icon as the system shows it, s*s
     * @param front the icon's own foreground layer if it has one, s*s, else null
     */
    public static int[] tile(int s, int[] art, int[] front) {
        return tile(s, art, front, STANDARD);
    }

    /** As above, at one of the brightness levels. */
    public static int[] tile(int s, int[] art, int[] front, int level) {
        level = Math.max(0, Math.min(LEVELS - 1, level));
        if (level == ORIGINAL) return original(s, art);
        Look look = level == ANODIZED ? ANODIZED_LOOK : LOOKS[Math.min(level, BRIGHT)];
        float[][] c = new float[3][s * s];
        Logo logo = find(s, art, front);
        Tint tint = level == ANODIZED ? Tint.of(mainHue(art, logo)) : null;
        if (logo == null) picture(s, art, c, look, tint);
        else {
            obsidian(s, c, look, tint);
            emboss(s, logo, c, look, tint);
        }
        return finish(s, c, look, tint);
    }

    // ------------------------------------------------------------------ the brightness levels

    /** The numbers that set how bright a tile is. Level 0 is the look the tiles had from the start. */
    private static final class Look {
        static final int[] RAMP_DARK = {0xEEF4FD, 0xB7C5D9, 0x647A9C, 0xD6E2F2, 0x98A9C1, 0x586C8D};
        static final int[] RAMP_LIGHT = {0xFAFCFF, 0xDCE6F4, 0xA6B8D4, 0xF0F5FC, 0xC2CFE2, 0x91A4C4};
        static final int[] DUO_DARK = {0x05060D, 0x131B29, 0x34445F, 0x7688A5, 0xBCCADF, 0xEEF4FD};
        static final int[] DUO_LIGHT = {0x131A26, 0x26324A, 0x4C5F82, 0x8A9DBA, 0xC8D5E8, 0xF6F9FF};

        final int top, middle, bottom, rim;
        final float sheen, base, facing, shadow, floor;
        final int[] ramp = new int[6], duo = new int[6];

        /** @param t 0 for the first look, 1 for the brightest */
        Look(float t) {
            this(t, .52f + .22f * t, .77f + .09f * t);
        }

        Look(float t, float base, float facing) {
            top = mix(0x1D2531, 0x4A5B73, t);
            middle = mix(0x0B1020, 0x27303E, t);
            bottom = mix(0x05060D, 0x141A25, t);
            rim = mix(0x222B3A, 0x3E4B5F, t);
            sheen = 1f + .2f * t;
            this.base = base;
            this.facing = facing;
            floor = .16f * t;
            shadow = .78f - .16f * t;
            for (int i = 0; i < 6; i++) {
                ramp[i] = mix(RAMP_DARK[i], RAMP_LIGHT[i], t);
                duo[i] = mix(DUO_DARK[i], DUO_LIGHT[i], t);
            }
        }
    }

    private static final Look[] LOOKS = {new Look(0f), new Look(.5f), new Look(1f)};

    /** The light on an anodized tile: its logo is lit a little less, so the metal keeps its tones. */
    private static final Look ANODIZED_LOOK = new Look(1f, .64f, .78f);

    // ------------------------------------------------------------------ finding the logo

    private static final class Logo {
        final float[] mask;
        final int[] colour;
        /** Full of fine detail: keep the detail instead of flattening it into plain metal. */
        final boolean detailed;
        Logo(float[] mask, int[] colour, boolean detailed) {
            this.mask = mask;
            this.colour = colour;
            this.detailed = detailed;
        }
    }

    /** The logo and its colours, or null when the icon is a picture with no logo to lift out. */
    private static Logo find(int s, int[] art, int[] front) {
        boolean[] whole = new boolean[s * s];
        Arrays.fill(whole, true);
        if (front != null) {
            float[] a = alpha(front);
            float cover = area(a) / (s * s);
            if (cover > .03f && cover < .5f && !solid(s, a)) {
                float[] m = tidy(s, a, whole);
                if (m != null) return new Logo(m, front, busy(s, front, m));
            }
        }
        boolean[] shape = new boolean[s * s];
        int inside = 0;
        for (int i = 0; i < shape.length; i++) if (shape[i] = (art[i] >>> 24) > 128) inside++;

        float[] m = separate(s, art, shape);
        if (m != null) m = tidy(s, m, shape);
        if (m == null) {
            // A see-through icon that is not a plain square or circle: its outline is the logo.
            float[] a = alpha(art);
            if (inside > .7f * s * s || solid(s, a)) return null;
            m = a;
        }
        m = fillPlate(s, m);
        float cover = area(m) / (s * s);
        if (cover < .012f || cover > .66f) return null;
        return new Logo(m, art, busy(s, art, m));
    }

    /**
     * A disc or card with details cut into it (a camera lens, a clock face) is filled back in, so the
     * details show as lighter and darker metal instead of as holes.
     */
    private static float[] fillPlate(int s, float[] mask) {
        boolean[] outside = new boolean[s * s];
        int[] stack = new int[s * s];
        int top = 0;
        for (int k = 0; k < s; k++) {
            for (int i : new int[]{k, (s - 1) * s + k, k * s, k * s + s - 1}) {
                if (!outside[i] && mask[i] <= .5f) { outside[i] = true; stack[top++] = i; }
            }
        }
        while (top > 0) {
            int i = stack[--top], x = i % s, y = i / s;
            int[] next = {x > 0 ? i - 1 : i, x < s - 1 ? i + 1 : i, y > 0 ? i - s : i, y < s - 1 ? i + s : i};
            for (int j : next) {
                if (!outside[j] && mask[j] <= .5f) { outside[j] = true; stack[top++] = j; }
            }
        }
        float[] filled = mask.clone();
        int holes = 0, all = 0;
        for (int i = 0; i < filled.length; i++) {
            if (outside[i]) continue;
            if (mask[i] <= .5f) holes++;
            filled[i] = 1;
            all++;
        }
        return holes > 0 && holes < .2f * all && solid(s, filled) && all > .94f * hull(s, filled) ? filled : mask;
    }

    /** Area of the convex outline around the shape. */
    private static double hull(int s, float[] m) {
        // Outermost pixel corners of every row, left to right and top to bottom, then a monotone chain.
        int[][] points = new int[s * 4 + 4][];
        int n = 0;
        for (int y = 0; y < s; y++) {
            int first = -1, last = -1;
            for (int x = 0; x < s; x++) {
                if (m[y * s + x] <= .5f) continue;
                if (first < 0) first = x;
                last = x;
            }
            if (first < 0) continue;
            points[n++] = new int[]{first, y};
            points[n++] = new int[]{first, y + 1};
            points[n++] = new int[]{last + 1, y};
            points[n++] = new int[]{last + 1, y + 1};
        }
        if (n < 3) return 0;
        Arrays.sort(points, 0, n, (a, b) -> a[0] != b[0] ? a[0] - b[0] : a[1] - b[1]);
        int[][] chain = new int[2 * n][];
        int k = 0;
        for (int i = 0; i < n; i++) {
            while (k >= 2 && turn(chain[k - 2], chain[k - 1], points[i]) <= 0) k--;
            chain[k++] = points[i];
        }
        for (int i = n - 2, floor = k + 1; i >= 0; i--) {
            while (k >= floor && turn(chain[k - 2], chain[k - 1], points[i]) <= 0) k--;
            chain[k++] = points[i];
        }
        double twice = 0;
        for (int i = 0; i + 1 < k; i++)
            twice += (double) chain[i][0] * chain[i + 1][1] - (double) chain[i + 1][0] * chain[i][1];
        return Math.abs(twice) / 2;
    }

    private static long turn(int[] o, int[] a, int[] b) {
        return (long) (a[0] - o[0]) * (b[1] - o[1]) - (long) (a[1] - o[1]) * (b[0] - o[0]);
    }

    private static float[] alpha(int[] px) {
        float[] a = new float[px.length];
        for (int i = 0; i < px.length; i++) a[i] = (px[i] >>> 24) / 255f;
        return a;
    }

    private static float area(float[] m) {
        float n = 0;
        for (float v : m) n += v;
        return n;
    }

    /** Little more than a filled square or circle, so a flat fill would hide the logo inside it. */
    private static boolean solid(int s, float[] m) {
        int n = 0, l = s, t = s, r = -1, b = -1;
        for (int i = 0; i < m.length; i++) {
            if (m[i] <= .5f) continue;
            int x = i % s, y = i / s;
            n++;
            l = Math.min(l, x); r = Math.max(r, x); t = Math.min(t, y); b = Math.max(b, y);
        }
        return n > 0 && r - l > s * .3f && b - t > s * .3f && n > .74f * (r - l + 1) * (b - t + 1);
    }

    /** Full of fine detail, like game art or a photo, rather than a few flat shapes. */
    private static boolean busy(int s, int[] px, float[] m) {
        boolean[] in = new boolean[s * s];
        for (int i = 0; i < in.length; i++) in[i] = m[i] > .9f;
        // Well inside the shape only, or every thin stroke would count as detail.
        float[] depth = depth(s, in);
        int seen = 0, edges = 0;
        for (int y = 1; y < s - 2; y++) {
            for (int x = 1; x < s - 2; x++) {
                int i = y * s + x;
                if (depth[i] <= 3 || depth[i + 2] <= 3 || depth[i + 2 * s] <= 3) continue;
                seen++;
                if (Math.max(diff(px[i], px[i + 2]), diff(px[i], px[i + 2 * s])) > 34) edges++;
            }
        }
        return seen > s && edges > .27f * seen;
    }

    private static int diff(int a, int b) {
        return Math.max(Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)),
                Math.max(Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)), Math.abs((a & 255) - (b & 255))));
    }

    /**
     * Works out the backdrop colour from a ring just inside the shape (allowing for a gradient) and
     * returns everything that differs from it. Null when the backdrop is not smooth.
     */
    private static float[] separate(int s, int[] px, boolean[] shape) {
        float[] depth = depth(s, shape);
        float lo = Math.max(2f, s * .035f), hi = s * .1f;
        int[] ring = new int[s * s];
        int n = 0;
        for (int i = 0; i < ring.length; i++) if (depth[i] >= lo && depth[i] <= hi) ring[n++] = i;
        if (n < s) return null;

        boolean[] use = new boolean[n];
        Arrays.fill(use, true);
        // Start from the commonest colour, so a decoration crossing the ring cannot drag the fit away.
        int[] count = new int[4096];
        int mode = 0;
        for (int k = 0; k < n; k++) {
            int b = bucket(px[ring[k]]);
            if (++count[b] > count[mode]) mode = b;
        }
        float[][] plane = new float[3][3];
        for (int channel = 0; channel < 3; channel++) {
            double sum = 0;
            int m = 0;
            for (int k = 0; k < n; k++) {
                if (bucket(px[ring[k]]) != mode) continue;
                sum += (px[ring[k]] >> (16 - 8 * channel)) & 255;
                m++;
            }
            plane[channel][2] = (float) (sum / m);
        }
        float[] reach = {90, 60, 44, 34};
        int good = 0;
        for (int pass = 0; pass <= reach.length; pass++) {
            float limit = reach[Math.min(pass, reach.length - 1)];
            good = 0;
            for (int k = 0; k < n; k++) {
                use[k] = distance(px[ring[k]], plane, ring[k] % s, ring[k] / s) < limit;
                if (use[k]) good++;
            }
            if (pass == reach.length) break;
            if (good < 12) return null;
            fit(s, px, ring, use, n, plane);
        }
        if (good < .66f * n) return null;

        float[] away = new float[s * s];
        int[] histogram = new int[442];
        int counted = 0;
        for (int i = 0; i < away.length; i++) {
            if (!shape[i] || depth[i] < 1.6f) continue;
            away[i] = distance(px[i], plane, i % s, i / s);
            histogram[Math.min(441, (int) away[i])]++;
            counted++;
        }
        // Where the logo contrasts strongly, faint patterns in the backdrop are left behind.
        float from = Math.max(24, Math.min(80, .3f * percentile(histogram, counted, .98f)));
        float[] mask = new float[s * s];
        for (int i = 0; i < mask.length; i++) {
            if (!shape[i] || depth[i] < 1.6f) continue;
            mask[i] = smooth((away[i] - from) / 44f) * ((px[i] >>> 24) / 255f);
        }
        return mask;
    }

    private static int bucket(int p) {
        return (((p >> 20) & 15) << 8) | (((p >> 12) & 15) << 4) | ((p >> 4) & 15);
    }

    private static float distance(int p, float[][] plane, int x, int y) {
        float dr = ((p >> 16) & 255) - (plane[0][0] * x + plane[0][1] * y + plane[0][2]);
        float dg = ((p >> 8) & 255) - (plane[1][0] * x + plane[1][1] * y + plane[1][2]);
        float db = (p & 255) - (plane[2][0] * x + plane[2][1] * y + plane[2][2]);
        return (float) Math.sqrt(dr * dr + dg * dg + db * db);
    }

    /** Least squares plane (colour = a*x + b*y + c) through the ring pixels in use, per channel. */
    private static void fit(int s, int[] px, int[] ring, boolean[] use, int n, float[][] plane) {
        double sx = 0, sy = 0, m = 0;
        for (int k = 0; k < n; k++) if (use[k]) { sx += ring[k] % s; sy += ring[k] / s; m++; }
        double mx = sx / m, my = sy / m, xx = 0, xy = 0, yy = 0;
        double[] mean = new double[3], xv = new double[3], yv = new double[3];
        for (int k = 0; k < n; k++) {
            if (!use[k]) continue;
            double x = ring[k] % s - mx, y = ring[k] / s - my;
            xx += x * x; xy += x * y; yy += y * y;
            for (int c = 0; c < 3; c++) {
                double v = (px[ring[k]] >> (16 - 8 * c)) & 255;
                mean[c] += v; xv[c] += x * v; yv[c] += y * v;
            }
        }
        double det = xx * yy - xy * xy;
        for (int c = 0; c < 3; c++) {
            double a = det > 1e-6 ? (xv[c] * yy - yv[c] * xy) / det : 0;
            double b = det > 1e-6 ? (yv[c] * xx - xv[c] * xy) / det : 0;
            plane[c][0] = (float) a;
            plane[c][1] = (float) b;
            plane[c][2] = (float) (mean[c] / m - a * mx - b * my);
        }
    }

    /** Drops specks, tiny lettering and decorations that hang off the edge of the icon. */
    private static float[] tidy(int s, float[] mask, boolean[] shape) {
        float[] depth = depth(s, shape);
        int[] part = new int[s * s], stack = new int[s * s];
        int[] size = new int[s * s / 2 + 2];
        boolean[] edge = new boolean[size.length];
        int parts = 0, largest = 0;
        for (int start = 0; start < mask.length; start++) {
            if (part[start] != 0 || mask[start] <= .45f || parts >= size.length - 1) continue;
            int id = ++parts, top = 0;
            stack[top++] = start;
            part[start] = id;
            while (top > 0) {
                int i = stack[--top];
                size[id]++;
                if (depth[i] < s * .04f) edge[id] = true;
                int x = i % s, y = i / s;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy, j = ny * s + nx;
                        if (nx < 0 || ny < 0 || nx >= s || ny >= s || part[j] != 0 || mask[j] <= .45f) continue;
                        part[j] = id;
                        stack[top++] = j;
                    }
                }
            }
            largest = Math.max(largest, size[id]);
        }
        if (parts == 0) return null;
        int least = Math.max(6, (int) (largest * .055f));
        int inner = 0, outer = 0;
        for (int id = 1; id <= parts; id++) {
            if (size[id] < least) continue;
            if (edge[id]) outer += size[id]; else inner += size[id];
        }
        boolean dropEdge = inner >= .2f * (inner + outer) && inner > s * s * .012f;
        boolean[] stray = strays(s, part, size, parts, largest);
        boolean[] keep = new boolean[s * s];
        boolean any = false;
        for (int i = 0; i < keep.length; i++) {
            int id = part[i];
            if (id != 0 && size[id] >= least && !stray[id] && !(dropEdge && edge[id])) keep[i] = any = true;
        }
        if (!any) return null;
        // Keep the soft edge pixels that touch a kept part, and nothing else.
        float[] out = new float[s * s];
        for (int y = 0; y < s; y++) {
            for (int x = 0; x < s; x++) {
                int i = y * s + x;
                boolean near = false;
                for (int dy = -1; dy <= 1 && !near; dy++)
                    for (int dx = -1; dx <= 1 && !near; dx++) {
                        int nx = x + dx, ny = y + dy;
                        near = nx >= 0 && ny >= 0 && nx < s && ny < s && keep[ny * s + nx];
                    }
                if (near) out[i] = mask[i];
            }
        }
        return out;
    }

    /** Small parts that are not next to any large part. */
    private static boolean[] strays(int s, int[] part, int[] size, int parts, int largest) {
        int[][] box = new int[parts + 1][];
        for (int id = 1; id <= parts; id++) box[id] = new int[]{s, s, -1, -1};
        for (int i = 0; i < part.length; i++) {
            int id = part[i];
            if (id == 0) continue;
            int x = i % s, y = i / s;
            box[id][0] = Math.min(box[id][0], x);
            box[id][1] = Math.min(box[id][1], y);
            box[id][2] = Math.max(box[id][2], x);
            box[id][3] = Math.max(box[id][3], y);
        }
        boolean[] stray = new boolean[size.length];
        float big = .14f * largest, reach = s * .085f;
        for (int id = 1; id <= parts; id++) {
            if (size[id] >= big) continue;
            stray[id] = true;
            for (int other = 1; other <= parts && stray[id]; other++) {
                if (size[other] < big) continue;
                float dx = Math.max(0, Math.max(box[other][0] - box[id][2], box[id][0] - box[other][2]));
                float dy = Math.max(0, Math.max(box[other][1] - box[id][3], box[id][1] - box[other][3]));
                if (Math.hypot(dx, dy) <= reach) stray[id] = false;
            }
        }
        return stray;
    }

    /** Distance from each pixel inside the shape to the nearest pixel outside it (or the border). */
    private static float[] depth(int s, boolean[] shape) {
        float[] d = new float[s * s];
        for (int i = 0; i < d.length; i++) d[i] = shape[i] ? 1e6f : 0;
        float diagonal = 1.4142f;
        for (int y = 0; y < s; y++) {
            for (int x = 0; x < s; x++) {
                int i = y * s + x;
                if (d[i] == 0) continue;
                float v = d[i];
                v = Math.min(v, x > 0 ? d[i - 1] + 1 : 1);
                v = Math.min(v, y > 0 ? d[i - s] + 1 : 1);
                v = Math.min(v, x > 0 && y > 0 ? d[i - s - 1] + diagonal : diagonal);
                v = Math.min(v, x < s - 1 && y > 0 ? d[i - s + 1] + diagonal : diagonal);
                d[i] = v;
            }
        }
        for (int y = s - 1; y >= 0; y--) {
            for (int x = s - 1; x >= 0; x--) {
                int i = y * s + x;
                if (d[i] == 0) continue;
                float v = d[i];
                v = Math.min(v, x < s - 1 ? d[i + 1] + 1 : 1);
                v = Math.min(v, y < s - 1 ? d[i + s] + 1 : 1);
                v = Math.min(v, x < s - 1 && y < s - 1 ? d[i + s + 1] + diagonal : diagonal);
                v = Math.min(v, x > 0 && y < s - 1 ? d[i + s - 1] + diagonal : diagonal);
                d[i] = v;
            }
        }
        return d;
    }

    // ------------------------------------------------------------------ anodized colour

    /** The hues an anodized plate can have, in degrees. Every app takes the nearest, so the set stays in tune. */
    private static final float[] HUES = {352, 14, 40, 145, 176, 197, 215, 232, 262, 298, 328};

    /**
     * The main colour of an app, in degrees and snapped to HUES, or -1 when the icon has none worth
     * showing (black, white and grey icons), which then get plain graphite titanium.
     */
    private static float mainHue(int[] art, Logo logo) {
        float[] bin = new float[36];
        float weight = 0;
        int seen = 0;
        for (int p : art) {
            if ((p >>> 24) < 200) continue;
            seen++;
            int r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
            int hi = Math.max(r, Math.max(g, b)), lo = Math.min(r, Math.min(g, b));
            if (hi < 48) continue;
            float sat = (hi - lo) / (float) hi;
            if (sat < .3f) continue;
            float span = hi - lo;
            float hue = hi == r ? ((g - b) / span + 6) % 6 : hi == g ? 2 + (b - r) / span : 4 + (r - g) / span;
            float w = sat * sat * (hi / 255f);
            bin[Math.min(35, (int) (hue * 6))] += w;
            weight += w;
        }
        if (seen == 0 || weight < .05f * seen) return -1;
        // The 30 degrees that hold the most colour, and where in them the colour sits.
        float best = -1;
        int at = 0;
        for (int i = 0; i < 36; i++) {
            float v = bin[(i + 35) % 36] + bin[i] + bin[(i + 1) % 36];
            if (v > best) { best = v; at = i; }
        }
        float lean = (bin[(at + 1) % 36] - bin[(at + 35) % 36]) / Math.max(1e-6f, best);
        // No colour clearly in front, as in a four-colour mark: a calm blue.
        float peak = best / weight < .38f ? 215 : (at * 10 + 5 + lean * 10 + 360) % 360;
        float nearest = HUES[0], gap = 999;
        for (float h : HUES) {
            float d = Math.abs(h - peak);
            d = Math.min(d, 360 - d);
            if (d < gap) { gap = d; nearest = h; }
        }
        return nearest;
    }

    /** HSL to 0xRRGGBB; hue in degrees. */
    private static int hsl(float h, float sat, float light) {
        float c = (1 - Math.abs(2 * light - 1)) * sat;
        float hp = (((h % 360) + 360) % 360) / 60f;
        float x = c * (1 - Math.abs(hp % 2 - 1));
        float r = 0, g = 0, b = 0;
        if (hp < 1) { r = c; g = x; }
        else if (hp < 2) { r = x; g = c; }
        else if (hp < 3) { g = c; b = x; }
        else if (hp < 4) { g = x; b = c; }
        else if (hp < 5) { r = x; b = c; }
        else { r = c; b = x; }
        float m = light - c / 2;
        return Math.round(clamp255((r + m) * 255)) << 16 | Math.round(clamp255((g + m) * 255)) << 8
                | Math.round(clamp255((b + m) * 255));
    }

    /** The colours of one anodized plate: its three tones, the light on it, its edge and the metal of the logo. */
    private static final class Tint {
        final int top, middle, bottom, sheen, glint, rim, bounce;
        final int[] ramp = new int[6], duo = new int[6];

        private Tint(int top, int middle, int bottom, int sheen, int glint, int rim, int bounce, float into) {
            this.top = top; this.middle = middle; this.bottom = bottom;
            this.sheen = sheen; this.glint = glint; this.rim = rim; this.bounce = bounce;
            for (int i = 0; i < 6; i++) ramp[i] = mix(Look.RAMP_LIGHT[i], sheen, into);
            duo[0] = mix(bottom, 0x000000, .45f);
            duo[1] = bottom;
            duo[2] = middle;
            duo[3] = mix(top, sheen, .4f);
            duo[4] = mix(sheen, 0xFFFFFF, .5f);
            duo[5] = 0xF6F9FF;
        }

        /** hue in degrees, or -1 for graphite */
        static Tint of(float hue) {
            if (hue < 0) return new Tint(0x3C4C66, 0x1A2231, 0x090D17, 0x8FA6C8, 0xC8D6EA, 0x34425A, 0x6F90C4, 0f);
            float k = hue > 20 && hue < 75 ? .9f : hue >= 120 && hue < 200 ? .92f : hue >= 205 && hue < 340 ? 1.1f : 1f;
            return new Tint(hsl(hue, .58f, .44f * k), hsl(hue, .64f, .27f * k), hsl(hue, .72f, .12f * k),
                    hsl(hue, .60f, .72f), hsl(hue, .50f, .88f), hsl(hue, .40f, .34f), hsl(hue, .62f, .62f), .12f);
        }
    }

    // ------------------------------------------------------------------ the app's own colours

    /** The app's own colours in the same shape, with the same polished edge and a little light on top. */
    private static int[] original(int s, int[] art) {
        Look look = LOOKS[BALANCED];
        float[][] c = new float[3][s * s];
        int solid = 0;
        for (int p : art) if ((p >>> 24) > 235) solid++;
        if (solid > .9f * s * s) {
            for (int i = 0; i < art.length; i++) {
                c[0][i] = (art[i] >> 16) & 255;
                c[1][i] = (art[i] >> 8) & 255;
                c[2][i] = art[i] & 255;
            }
        } else {
            // A shaped old-style icon: seat it on a plate instead of letting its own outline show.
            obsidian(s, c, look, null);
            float k = .78f, off = (1 - k) * s / 2f;
            for (int y = 0; y < s; y++) {
                for (int x = 0; x < s; x++) {
                    float sx = (x + .5f - off) / k - .5f, sy = (y + .5f - off) / k - .5f;
                    if (sx < -.5f || sy < -.5f || sx > s - .5f || sy > s - .5f) continue;
                    int x0 = (int) Math.floor(sx), y0 = (int) Math.floor(sy);
                    float fx = sx - x0, fy = sy - y0;
                    float[] argb = new float[4];
                    for (int dy = 0; dy < 2; dy++) {
                        for (int dx = 0; dx < 2; dx++) {
                            int q = art[Math.max(0, Math.min(s - 1, y0 + dy)) * s + Math.max(0, Math.min(s - 1, x0 + dx))];
                            float wgt = (dx == 0 ? 1 - fx : fx) * (dy == 0 ? 1 - fy : fy);
                            float a = (q >>> 24) / 255f;
                            argb[0] += wgt * a;
                            argb[1] += wgt * a * ((q >> 16) & 255);
                            argb[2] += wgt * a * ((q >> 8) & 255);
                            argb[3] += wgt * a * (q & 255);
                        }
                    }
                    if (argb[0] <= .001f) continue;
                    int i = y * s + x;
                    float a = argb[0];
                    c[0][i] += (argb[1] / a - c[0][i]) * a;
                    c[1][i] += (argb[2] / a - c[1][i]) * a;
                    c[2][i] += (argb[3] / a - c[2][i]) * a;
                }
            }
        }
        for (int y = 0; y < s; y++)
            for (int x = 0; x < s; x++)
                reflections(s, c, y * s + x, (x + .5f) / s, (y + .5f) / s, .32f, STEEL, TITANIUM);
        return finish(s, c, look, null);
    }

    // ------------------------------------------------------------------ the obsidian tile

    private static final int STEEL = 0x4E627B, TITANIUM = 0x8B9BAF, SILVER = 0xD2DEED;

    private static void obsidian(int s, float[][] c, Look look, Tint tint) {
        int top = tint != null ? tint.top : look.top, middle = tint != null ? tint.middle : look.middle;
        int bottom = tint != null ? tint.bottom : look.bottom;
        int steel = tint != null ? tint.sheen : STEEL, glint = tint != null ? tint.glint : TITANIUM;
        for (int y = 0; y < s; y++) {
            for (int x = 0; x < s; x++) {
                int i = y * s + x;
                float u = (x + .5f) / s, v = (y + .5f) / s, t = (u + v) / 2;
                if (t < .45f) set(c, i, top, middle, t / .45f);
                else set(c, i, middle, bottom, (t - .45f) / .55f);
                reflections(s, c, i, u, v, look.sheen, steel, glint);
            }
        }
    }

    /** The curved highlights of polished black metal. */
    private static void reflections(int s, float[][] c, int i, float u, float v, float strength, int steel, int glint) {
        // A broad reflection from above, ending in a crisp curve.
        float curve = .60f - .36f * u + .11f * (float) Math.sin(u * 3.9f);
        float above = (curve - v) * s;
        float a = smooth(above / 1.6f + .5f) * (.07f + .36f * (float) Math.exp(-Math.max(0, above) / (s * .15f)));
        blend(c, i, steel, a * strength);
        // A thin streak near the foot.
        float foot = .83f + .075f * (float) Math.sin(u * 2.9f + .4f);
        float q = (v - foot) / .032f;
        blend(c, i, steel, .40f * (float) Math.exp(-q * q) * (float) Math.sin(Math.PI * u) * strength);
        // A soft glint in the lit corner.
        float g = ((u - .2f) * (u - .2f) + (v - .08f) * (v - .08f)) / .045f;
        blend(c, i, glint, .17f * (float) Math.exp(-g) * strength);
    }

    // ------------------------------------------------------------------ the raised titanium logo

    private static final float[] RAMP_AT = {0f, .26f, .47f, .59f, .78f, 1f};

    private static void emboss(int s, Logo logo, float[][] c, Look look, Tint tint) {
        int l = s, t = s, r = -1, b = -1;
        for (int i = 0; i < logo.mask.length; i++) {
            if (logo.mask[i] <= .35f) continue;
            l = Math.min(l, i % s); r = Math.max(r, i % s); t = Math.min(t, i / s); b = Math.max(b, i / s);
        }
        if (r < l) return;
        float w = r - l + 1, h = b - t + 1;
        // Every logo gets the same share of its tile; long wordmarks may use a little more width.
        float k = w > 1.9f * h ? .74f * s / w : .60f * s / Math.max(w, h);
        k = Math.min(k, 2.6f);
        float cx = l + w / 2, cy = t + h / 2;

        float[] mask = new float[s * s];
        int[] colour = new int[s * s];
        for (int y = 0; y < s; y++) {
            for (int x = 0; x < s; x++) {
                float sx = (x + .5f - s / 2f) / k + cx - .5f, sy = (y + .5f - s / 2f) / k + cy - .5f;
                mask[y * s + x] = sample(s, logo.mask, sx, sy);
                int nx = Math.max(0, Math.min(s - 1, Math.round(sx))), ny = Math.max(0, Math.min(s - 1, Math.round(sy)));
                colour[y * s + x] = logo.colour[ny * s + nx];
            }
        }
        // Crisp the edge back up after scaling.
        float sharp = Math.max(1f, k);
        for (int i = 0; i < mask.length; i++) mask[i] = clamp((mask[i] - .5f) * sharp * 1.15f + .5f);

        // Darker and lighter parts of the original stay darker and lighter, in metal.
        float[] tone = new float[s * s];
        int[] histogram = new int[256];
        int n = 0;
        for (int i = 0; i < mask.length; i++) {
            if (mask[i] <= .8f) continue;
            histogram[luma(colour[i])]++;
            n++;
        }
        int lo = percentile(histogram, n, .012f), hi = percentile(histogram, n, .988f);
        boolean shaded = hi - lo > 44;
        float floor = (hi - lo > 90 ? .36f : .5f) + look.floor;
        for (int i = 0; i < tone.length; i++)
            tone[i] = shaded ? floor + (1 - floor) * clamp((luma(colour[i]) - lo) / (float) (hi - lo)) : 1f;
        tone = blur(s, tone, 1, 1);
        boolean several = severalColours(mask, colour);
        int[] detail = logo.detailed ? duotone(s, colour, mask, tint != null ? tint.duo : look.duo) : null;

        // Where one colour meets another inside the logo, cut a fine groove.
        float[] groove = new float[s * s];
        for (int y = 2; y < s - 2; y++) {
            for (int x = 2; x < s - 2; x++) {
                int i = y * s + x;
                if (mask[i - 2] < .8f || mask[i + 2] < .8f || mask[i - 2 * s] < .8f || mask[i + 2 * s] < .8f) continue;
                int d = Math.max(diff(colour[i - 1], colour[i + 1]), diff(colour[i - s], colour[i + s]));
                groove[i] = logo.detailed ? 0 : smooth((d - 56) / 70f);
            }
        }
        groove = blur(s, groove, 1, 1);

        boolean[] in = new boolean[s * s];
        for (int i = 0; i < in.length; i++) in[i] = mask[i] > .5f;
        float[] depth = depth(s, in);
        int[] widths = new int[s + 1];
        int covered = 0;
        for (int i = 0; i < depth.length; i++) {
            if (!in[i]) continue;
            widths[Math.min(s, Math.round(depth[i]))]++;
            covered++;
        }
        float bevel = tint != null ? Math.max(1.5f, Math.min(s * .02f, .5f * percentile(widths, covered, .9f)))
                : Math.max(1.8f, Math.min(s * .042f, .8f * percentile(widths, covered, .9f)));
        float[] height = new float[s * s];
        for (int i = 0; i < height.length; i++) {
            float d = 1 - Math.min(1, depth[i] / bevel);
            // Anodized tiles get a machined chamfer, the plain titanium ones the rounder first look.
            float profile = tint != null ? 1 - d * (1 - .35f * d) : (float) Math.sqrt(1 - d * d);
            height[i] = in[i] ? profile * (1 - .55f * groove[i]) : 0;
        }
        height = blur(s, height, 1, 2);

        // A soft shadow cast down and to the right.
        float[] shadow = blur(s, mask, Math.max(1, Math.round(s * .022f)), 3);
        int dx = Math.round(s * .014f), dy = Math.round(s * .032f);
        for (int y = 0; y < s; y++) {
            for (int x = 0; x < s; x++) {
                if (x < dx || y < dy) continue;
                float a = look.shadow * shadow[(y - dy) * s + x - dx];
                for (int ch = 0; ch < 3; ch++) c[ch][y * s + x] *= 1 - a;
            }
        }

        float left = s / 2f - w * k / 2, topEdge = s / 2f - h * k / 2;
        // Light from the upper left.
        float lx = -.48f, ly = -.62f, lz = .62f;
        float hx = lx, hy = ly, hz = lz + 1;
        float len = (float) Math.sqrt(hx * hx + hy * hy + hz * hz);
        hx /= len; hy /= len; hz /= len;
        for (int y = 1; y < s - 1; y++) {
            for (int x = 1; x < s - 1; x++) {
                int i = y * s + x;
                float a = mask[i];
                if (a <= 0) continue;
                float relief = tint != null ? .62f : .62f;
                float gx = (height[i + 1] - height[i - 1]) * bevel * relief;
                float gy = (height[i + s] - height[i - s]) * bevel * relief;
                float nl = (float) Math.sqrt(gx * gx + gy * gy + 1);
                float nx = -gx / nl, ny = -gy / nl, nz = 1 / nl;

                float u = clamp((x - left) / (w * k)), v = clamp((y - topEdge) / (h * k));
                float along = clamp((u + v) / 2 + .13f * (float) Math.sin(u * 3.14f) - .07f);
                int base = ramp(RAMP_AT, tint != null ? tint.ramp : look.ramp, along);
                // Logos of several colours get calmer metal, so their parts stay distinct.
                if (several) base = mix(base, tint != null ? mix(0xD8E0EC, tint.sheen, .12f) : 0xC4D1E4, .6f);
                float shade = tone[i];
                if (detail != null) { base = detail[i]; shade = 1; }

                float facing = Math.max(0, nx * lx + ny * ly + nz * lz);
                float shine = (float) Math.pow(Math.max(0, nx * hx + ny * hy + nz * hz), 30);
                float flat = (float) Math.pow(hz, 30);
                float bounce = (float) Math.pow(Math.max(0, nx * .62f + ny * .72f), 2);
                float light = look.base + look.facing * facing;
                for (int ch = 0; ch < 3; ch++) {
                    int shift = 16 - 8 * ch;
                    float v2 = ((base >> shift) & 255) * light * shade
                            + Math.max(0, shine - flat) * 190 * shade
                            + bounce * (((tint != null ? tint.bounce : 0x6F90C4) >> shift) & 255) * .42f;
                    v2 *= 1 - (several ? .56f : .38f) * groove[i];
                    c[ch][i] += (Math.min(255, v2) - c[ch][i]) * a;
                }
            }
        }
    }

    /** True when the logo is made of distinctly different hues, like a four-colour mark. */
    private static boolean severalColours(float[] mask, int[] colour) {
        int[] hues = new int[6];
        int n = 0;
        for (int i = 0; i < mask.length; i++) {
            if (mask[i] <= .8f) continue;
            n++;
            int r = (colour[i] >> 16) & 255, g = (colour[i] >> 8) & 255, b = colour[i] & 255;
            int high = Math.max(r, Math.max(g, b)), span = high - Math.min(r, Math.min(g, b));
            if (span < 70) continue;
            float hue = high == r ? (g - b) / (float) span : high == g ? 2 + (b - r) / (float) span
                    : 4 + (r - g) / (float) span;
            hues[((int) Math.floor(hue + .5f) + 6) % 6]++;
        }
        int found = 0;
        for (int count : hues) if (count > .09f * n) found++;
        return found >= 2;
    }

    /** The detail of a busy logo, recast in the picture palette. */
    private static int[] duotone(int s, int[] colour, float[] mask, int[] palette) {
        float[] light = new float[s * s];
        for (int i = 0; i < light.length; i++) light[i] = luma(colour[i]);
        float[] local = blur(s, light, Math.max(2, s / 20), 2);
        int[] histogram = new int[256];
        int n = 0;
        for (int i = 0; i < light.length; i++) {
            light[i] = clamp255(light[i] + .7f * (light[i] - local[i]));
            if (mask[i] > .8f) { histogram[(int) light[i]]++; n++; }
        }
        int lo = percentile(histogram, n, .03f), hi = percentile(histogram, n, .97f);
        int[] out = new int[s * s];
        for (int i = 0; i < out.length; i++)
            out[i] = ramp(DUO_AT, palette, .2f + .8f * clamp((light[i] - lo) / Math.max(40f, hi - lo)));
        return out;
    }

    // ------------------------------------------------------------------ pictures

    private static final float[] DUO_AT = {0f, .22f, .45f, .68f, .86f, 1f};

    /** Game art and photos keep the whole picture, recast as a polished titanium relief. */
    private static void picture(int s, int[] art, float[][] c, Look look, Tint tint) {
        float[] light = new float[s * s];
        for (int i = 0; i < light.length; i++) light[i] = luma(art[i]) * ((art[i] >>> 24) / 255f);
        float[] local = blur(s, light, Math.max(2, s / 18), 2);
        float[] detail = new float[s * s];
        int[] histogram = new int[256];
        for (int i = 0; i < detail.length; i++) {
            detail[i] = Math.max(0, Math.min(255, light[i] + .7f * (light[i] - local[i])));
            histogram[(int) detail[i]]++;
        }
        int lo = percentile(histogram, s * s, .03f), hi = percentile(histogram, s * s, .975f);
        float span = Math.max(40, hi - lo);
        float[] soft = blur(s, light, 1, 1);
        for (int y = 0; y < s; y++) {
            for (int x = 0; x < s; x++) {
                int i = y * s + x;
                float v = (float) Math.pow(clamp((detail[i] - lo) / span), 1.18f);
                int colour = ramp(DUO_AT, tint != null ? tint.duo : look.duo, v);
                float gx = x > 0 && x < s - 1 ? soft[i + 1] - soft[i - 1] : 0;
                float gy = y > 0 && y < s - 1 ? soft[i + s] - soft[i - s] : 0;
                float relief = Math.max(-46, Math.min(58, (gx * .6f + gy * .8f) * .42f));
                c[0][i] = clamp255(((colour >> 16) & 255) + relief * .9f);
                c[1][i] = clamp255(((colour >> 8) & 255) + relief * .95f);
                c[2][i] = clamp255((colour & 255) + relief * 1.05f);
                reflections(s, c, i, (x + .5f) / s, (y + .5f) / s, .55f * look.sheen,
                        tint != null ? tint.sheen : STEEL, tint != null ? tint.glint : TITANIUM);
            }
        }
    }

    // ------------------------------------------------------------------ rounded corners and rim

    private static int[] finish(int s, float[][] c, Look look, Tint tint) {
        int[] out = new int[s * s];
        float half = s / 2f, radius = s * CORNER, inner = half - radius;
        float rim = .9f + s * .011f;
        for (int y = 0; y < s; y++) {
            for (int x = 0; x < s; x++) {
                int i = y * s + x;
                float px = x + .5f - half, py = y + .5f - half;
                float qx = Math.abs(px) - inner, qy = Math.abs(py) - inner;
                float ox = Math.max(qx, 0), oy = Math.max(qy, 0);
                float corner = (float) Math.sqrt(ox * ox + oy * oy);
                float d = corner + Math.min(Math.max(qx, qy), 0) - radius;
                float cover = clamp(.5f - d);
                if (cover <= 0) continue;
                if (d > -rim - 1) {
                    float nx, ny;
                    if (corner > 0) { nx = Math.copySign(ox / corner, px); ny = Math.copySign(oy / corner, py); }
                    else if (qx > qy) { nx = Math.copySign(1, px); ny = 0; }
                    else { nx = 0; ny = Math.copySign(1, py); }
                    float toward = -(nx * .6f + ny * .8f);
                    int metal;
                    if (toward > 0) metal = mix(STEEL, SILVER, (float) Math.pow(toward, 1.4f));
                    else if (toward > -.55f) metal = mix(STEEL, tint != null ? tint.rim : look.rim, -toward / .55f);
                    else metal = mix(tint != null ? tint.rim : look.rim, TITANIUM, (-toward - .55f) / .45f * .8f);
                    if (tint != null) metal = mix(metal, tint.sheen, .22f);
                    blend(c, i, metal, clamp(d + rim + .5f));
                }
                out[i] = Math.round(cover * 255) << 24 | Math.round(clamp255(c[0][i])) << 16
                        | Math.round(clamp255(c[1][i])) << 8 | Math.round(clamp255(c[2][i]));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ small helpers

    private static float sample(int s, float[] m, float x, float y) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        float fx = x - x0, fy = y - y0;
        float a = at(s, m, x0, y0), b = at(s, m, x0 + 1, y0), c = at(s, m, x0, y0 + 1), d = at(s, m, x0 + 1, y0 + 1);
        return (a + (b - a) * fx) * (1 - fy) + (c + (d - c) * fx) * fy;
    }

    private static float at(int s, float[] m, int x, int y) {
        return x < 0 || y < 0 || x >= s || y >= s ? 0 : m[y * s + x];
    }

    private static float[] blur(int s, float[] in, int radius, int passes) {
        float[] a = in.clone(), b = new float[s * s];
        for (int pass = 0; pass < passes; pass++) {
            for (int line = 0; line < s; line++) box(a, b, line * s, 1, s, radius);
            for (int line = 0; line < s; line++) box(b, a, line, s, s, radius);
        }
        return a;
    }

    private static void box(float[] from, float[] to, int start, int step, int n, int radius) {
        float sum = 0, width = 2 * radius + 1;
        for (int k = -radius; k <= radius; k++) sum += from[start + step * Math.max(0, Math.min(n - 1, k))];
        for (int k = 0; k < n; k++) {
            to[start + step * k] = sum / width;
            sum += from[start + step * Math.min(n - 1, k + radius + 1)] - from[start + step * Math.max(0, k - radius)];
        }
    }

    private static int percentile(int[] histogram, int n, float share) {
        int seen = 0;
        for (int v = 0; v < histogram.length; v++) {
            seen += histogram[v];
            if (seen > share * n) return v;
        }
        return histogram.length - 1;
    }

    private static int luma(int p) {
        return (((p >> 16) & 255) * 54 + ((p >> 8) & 255) * 183 + (p & 255) * 19) >> 8;
    }

    private static float clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

    private static float clamp255(float v) { return v < 0 ? 0 : v > 255 ? 255 : v; }

    private static float smooth(float v) {
        v = clamp(v);
        return v * v * (3 - 2 * v);
    }

    private static int mix(int a, int b, float f) {
        f = clamp(f);
        int out = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            int from = (a >> shift) & 255, to = (b >> shift) & 255;
            out |= Math.round(from + (to - from) * f) << shift;
        }
        return out;
    }

    private static int ramp(float[] at, int[] colours, float v) {
        int k = 0;
        while (k < at.length - 2 && v > at[k + 1]) k++;
        return mix(colours[k], colours[k + 1], (v - at[k]) / (at[k + 1] - at[k]));
    }

    private static void set(float[][] c, int i, int a, int b, float f) {
        int v = mix(a, b, f);
        c[0][i] = (v >> 16) & 255;
        c[1][i] = (v >> 8) & 255;
        c[2][i] = v & 255;
    }

    private static void blend(float[][] c, int i, int colour, float alpha) {
        if (alpha <= 0) return;
        c[0][i] += (((colour >> 16) & 255) - c[0][i]) * alpha;
        c[1][i] += (((colour >> 8) & 255) - c[1][i]) * alpha;
        c[2][i] += ((colour & 255) - c[2][i]) * alpha;
    }
}
