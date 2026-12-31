package in.arceas.titaniumnoir;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import javax.imageio.ImageIO;

/**
 * Checks the parts of the launcher that do not need a phone: how icons are drawn, where the grid
 * puts things, and which widget is picked. Run by the build before anything is packaged.
 * Usage: java -cp out in.arceas.titaniumnoir.UnitTests [pictures-folder]
 */
public class UnitTests {
    private static final int S = 144;
    private static int failures, checks;

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        icons(args.length > 0 ? new File(args[0]) : null);
        brightness();
        springs();
        grid();
        widgets();
        picker();
        System.out.println(checks + " checks, " + failures + " failed");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAILED: " + what);
        }
    }

    // ------------------------------------------------------------------ icons

    private static void icons(File pictures) throws Exception {
        String[] names = {"plate", "ring", "picture", "outline", "empty", "flat"};
        int[][] art = {plate(), ring(), picture(), outline(), new int[S * S], flat()};
        BufferedImage sheet = new BufferedImage(S * names.length * 2 + 20, S + 20, BufferedImage.TYPE_INT_ARGB);
        long start = System.nanoTime();
        for (int i = 0; i < names.length; i++) {
            int[] out = Render.tile(S, art[i], null);
            String n = names[i];
            check(out.length == S * S, n + ": size");
            check((out[0] >>> 24) == 0, n + ": corner is see-through");
            check((out[S / 2 * S + S / 2] >>> 24) == 255, n + ": middle is solid");
            int first = -1;
            for (int x = 0; x < S && first < 0; x++) if ((out[x] >>> 24) >= 128) first = x;
            check(first >= S * .14 && first <= S * .28, n + ": top edge starts where a 22% corner ends (" + first + ")");
            check(Arrays.equals(out, Render.tile(S, art[i], null)), n + ": same every time");
            if (i < 2 || i == 3) {
                int[] titanium = Render.tile(S, art[i], null, Render.BRIGHT);
                double[] mean = mean(titanium);
                check(mean[0] < 125, n + ": titanium is dark overall (" + (int) mean[0] + ")");
                check(mean[3] >= mean[1], n + ": titanium is cool, blue at least as strong as red");
                check(max(titanium) >= 150, n + ": titanium has a bright edge to catch the light");
            }
            sheet.setRGB(10 + i * S * 2, 10, S, S, art[i], 0, S);
            sheet.setRGB(10 + i * S * 2 + S, 10, S, S, out, 0, S);
        }
        long ms = (System.nanoTime() - start) / 1_000_000;
        check(ms < 4000, "six icons in " + ms + " ms");
        int[] small = Render.tile(48, scaled(plate(), 48), null);
        check(small.length == 48 * 48, "small size");
        if (pictures != null) {
            pictures.mkdirs();
            ImageIO.write(sheet, "png", new File(pictures, "synthetic.png"));
        }
    }

    // ------------------------------------------------------------------ styles

    /** The five icon styles: the three titanium brightnesses, the anodized colours and the apps' own. */
    private static void brightness() {
        String[] names = {"plate", "ring", "picture", "outline"};
        int[][] art = {plate(), ring(), picture(), outline()};
        int titanium = Render.BRIGHT + 1;
        for (int i = 0; i < art.length; i++) {
            String n = names[i];
            double[] level = new double[titanium];
            for (int l = 0; l < Render.LEVELS; l++) {
                int[] out = Render.tile(S, art[i], null, l);
                check((out[0] >>> 24) == 0, n + " at " + l + ": corner is see-through");
                check((out[S / 2 * S + S / 2] >>> 24) == 255, n + " at " + l + ": middle is solid");
                check(Arrays.equals(out, Render.tile(S, art[i], null, l)), n + " at " + l + ": same every time");
                check(Arrays.equals(Render.tile(S, art[i], art[i], l), Render.tile(S, art[i], art[i], l)),
                        n + " at " + l + ": the front layer is drawn the same every time");
                if (l < titanium) {
                    level[l] = mean(out)[0];
                    double[] c = mean(out);
                    check(c[3] >= c[1], n + " at " + l + ": titanium is still cool, blue at least as strong as red");
                }
            }
            System.out.println("brightness " + n + ": deep " + (int) level[0] + ", balanced " + (int) level[1]
                    + ", bright " + (int) level[2]);
            check(level[0] < level[1] && level[1] < level[2], n + ": each titanium level is brighter than the one before");
            if (i != 2) check(level[Render.BRIGHT] >= level[Render.DEEP] * 1.15, n + ": the brightest is clearly brighter than the deepest");
            check(level[Render.BRIGHT] < 140, n + ": the brightest titanium is still dark luxury, not washed out (" + (int) level[2] + ")");
            check(Arrays.equals(Render.tile(S, art[i], null), Render.tile(S, art[i], null, Render.STANDARD)),
                    n + ": the standard style is the one used by default");
        }
        check(Render.STANDARD == Render.ANODIZED, "icons are anodized unless the user chooses otherwise");

        // anodized: each plate takes the colour of its app, and stays a deep jewel tone rather than washed out
        double[] blue = mean(Render.tile(S, plate(), null, Render.ANODIZED));
        check(blue[3] > blue[1] * 1.3, "a blue app gets a blue plate (red " + (int) blue[1] + ", blue " + (int) blue[3] + ")");
        double[] red = mean(Render.tile(S, outline(), null, Render.ANODIZED));
        check(red[1] > red[3] * 1.3, "a red app gets a red plate (red " + (int) red[1] + ", blue " + (int) red[3] + ")");
        double[] grey = mean(Render.tile(S, ring(), null, Render.ANODIZED));
        check(grey[3] >= grey[1], "an app with no colour of its own gets a cool graphite plate");
        for (int i = 0; i < art.length; i++) {
            double luma = mean(Render.tile(S, art[i], null, Render.ANODIZED))[0];
            check(luma > 28 && luma < 150, names[i] + ": anodized is rich but not washed out or black (" + (int) luma + ")");
        }
        check(spread(Render.tile(S, plate(), null, Render.ANODIZED)) > 40, "an anodized plate is really coloured, not grey");
        check(!Arrays.equals(Render.tile(S, plate(), null, Render.ANODIZED), Render.tile(S, plate(), null, Render.BRIGHT)),
                "anodized and titanium look different");

        // original: the app's own colours, only given the shape and the finish
        int[] own = Render.tile(S, flat(), null, Render.ORIGINAL);
        double[] c = mean(own);
        check(c[3] > c[1] * 1.3, "original keeps the colour of the app (red " + (int) c[1] + ", blue " + (int) c[3] + ")");
        check((own[0] >>> 24) == 0 && (own[S / 2 * S + S / 2] >>> 24) == 255, "original is shaped like the others");
        check(mean(Render.tile(S, plate(), null, Render.ORIGINAL))[0] > mean(Render.tile(S, plate(), null, Render.ANODIZED))[0],
                "original keeps a white plate white, so it is brighter than anodized");

        // out-of-range styles must not crash a start: the stored choice could be anything
        check(Render.tile(S, plate(), null, 7).length == S * S && Render.tile(S, plate(), null, -3).length == S * S,
                "a level out of range still draws");
    }

    /** How far apart the strongest and weakest colour channel are, on average: 0 for grey. */
    private static double spread(int[] px) {
        double total = 0;
        int n = 0;
        for (int p : px) {
            if ((p >>> 24) < 200) continue;
            int r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
            total += Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
            n++;
        }
        return total / Math.max(1, n);
    }

    // ------------------------------------------------------------------ springs

    private static void springs() {
        check(Spring.settle(.7f, 0f) == 0f && Spring.settle(.7f, -1f) == 0f, "a spring starts at 0");
        check(Spring.settle(.7f, 1f) == 1f && Spring.settle(.7f, 2f) == 1f, "a spring ends at 1");
        float peak = 0, calm = 0;
        for (int i = 0; i <= 1000; i++) {
            peak = Math.max(peak, Spring.settle(.7f, i / 1000f));
            calm = Math.max(calm, Spring.settle(.999f, i / 1000f));
        }
        check(peak > 1.01f && peak < 1.15f, "a damping of .7 overshoots a little (" + peak + ")");
        check(calm < 1.002f, "a damping near 1 does not overshoot (" + calm + ")");
        check(Math.abs(Spring.settle(.6f, .9f) - 1f) < .01f, "it is nearly at rest well before the end");

        // the cascade: the lower the row, the further it trails a page that is being swiped, and all of them settle
        float[] trail = new float[6];
        Spring.Mass[] rows = new Spring.Mass[6];
        for (int i = 0; i < rows.length; i++) rows[i] = new Spring.Mass(Spring.rowStiffness(i), Spring.ROW_RATIO);
        float finger = 0, swing = 0;
        for (int frame = 0; frame < 48; frame++) { // 0.8 s of a swipe at two pages a second
            finger += 2f / 60;
            for (Spring.Mass r : rows) {
                r.target = finger;
                r.advance(1f / 60);
            }
        }
        for (int i = 0; i < rows.length; i++) trail[i] = finger - rows[i].x;
        for (int i = 1; i < rows.length; i++) check(trail[i] > trail[i - 1], "row " + i + " trails further behind than row " + (i - 1));
        check(trail[0] > 0f && trail[0] < .09f, "the top row hardly trails (" + trail[0] + " pages)");
        check(trail[5] > .1f && trail[5] < .3f, "the bottom row trails by a visible but small amount (" + trail[5] + " pages)");
        boolean allRest = false;
        for (int frame = 0; frame < 120 && !allRest; frame++) { // the finger stops: they catch up and stop
            allRest = true;
            for (Spring.Mass r : rows) {
                if (!r.advance(1f / 60)) allRest = false;
                swing = Math.max(swing, r.x - finger);
            }
        }
        check(allRest, "the rows come to rest within two seconds of the page stopping");
        check(swing < .08f, "catching up swings past by a small amount only (" + swing + " pages)");

        // the drawer: critically damped, never past either end, comes to rest quickly
        Spring.Mass drawer = new Spring.Mass(380f, 1f);
        drawer.x = 0;
        drawer.v = 0;
        drawer.target = 1;
        float t = 0, top = 0;
        boolean done = false;
        while (!done && t < 3f) {
            done = drawer.advance(1 / 60f);
            t += 1 / 60f;
            top = Math.max(top, drawer.x);
        }
        check(done && t < 1.2f, "the drawer comes to rest in " + t + " s");
        check(top <= 1.0005f && drawer.x == 1f, "the drawer does not go past open (" + top + ")");

        // a flick keeps its direction: carried by the speed it had, the weight is ahead of one let go from rest
        Spring.Mass slow = new Spring.Mass(380f, 1f), fast = new Spring.Mass(380f, 1f);
        slow.target = fast.target = 1;
        fast.v = 3f;
        slow.advance(1 / 30f);
        fast.advance(1 / 30f);
        check(fast.x > slow.x && fast.x > 0, "a flick goes on the way it was going");

        // a page that is let go with speed swings a little past, then back
        Spring.Mass page = new Spring.Mass(330f, .88f);
        page.x = 0;
        page.v = 8f;
        page.target = 1;
        float far = 0;
        done = false;
        t = 0;
        while (!done && t < 3f) {
            done = page.advance(1 / 60f);
            t += 1 / 60f;
            far = Math.max(far, page.x);
        }
        check(done && page.x == 1f, "a page comes to rest on its target");
        check(far > 1f && far < 1.12f, "a fast flick swings a little past the page (" + far + ")");

        // the press spring that lets go: lively, swings past 1 and settles
        Spring.Mass press = new Spring.Mass(380f, .42f);
        press.x = .9f;
        press.target = 1;
        float over = 0;
        done = false;
        t = 0;
        while (!done && t < 3f) {
            done = press.advance(1 / 60f);
            t += 1 / 60f;
            over = Math.max(over, press.x);
        }
        check(done && over > 1.001f && over < 1.08f && t < 1.5f, "a tile springs back with a little bounce (" + over + ", " + t + " s)");

        // a slow frame must not make it unstable
        Spring.Mass stiff = new Spring.Mass(900f, 1f);
        stiff.x = 1;
        stiff.target = .9f;
        done = false;
        for (int i = 0; i < 400 && !done; i++) {
            done = stiff.advance(.05f);
            check(!Float.isNaN(stiff.x) && Math.abs(stiff.x) < 2f, "stable on a slow frame");
        }
        check(done, "it settles even when frames are slow");
    }

    private static double[] mean(int[] px) {
        double luma = 0, r = 0, b = 0;
        int n = 0;
        for (int p : px) {
            if ((p >>> 24) < 200) continue;
            int cr = (p >> 16) & 255, cg = (p >> 8) & 255, cb = p & 255;
            luma += .299 * cr + .587 * cg + .114 * cb;
            r += cr;
            b += cb;
            n++;
        }
        return new double[]{luma / n, r / n, 0, b / n};
    }

    private static int max(int[] px) {
        int best = 0;
        for (int p : px) {
            if ((p >>> 24) < 200) continue;
            best = Math.max(best, (int) (.299 * ((p >> 16) & 255) + .587 * ((p >> 8) & 255) + .114 * (p & 255)));
        }
        return best;
    }

    private static Graphics2D canvas(BufferedImage b) {
        Graphics2D g = b.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        return g;
    }

    private static int[] pixels(BufferedImage b) { return b.getRGB(0, 0, b.getWidth(), b.getHeight(), null, 0, b.getWidth()); }

    private static int[] scaled(int[] art, int s) {
        BufferedImage from = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        from.setRGB(0, 0, S, S, art, 0, S);
        BufferedImage to = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = canvas(to);
        g.drawImage(from, 0, 0, s, s, null);
        g.dispose();
        return pixels(to);
    }

    /** A white plate with a blue disc, like most apps. */
    private static int[] plate() {
        BufferedImage b = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = canvas(b);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, S, S);
        g.setColor(new Color(0x2B6CF0));
        g.fillOval((int) (S * .22), (int) (S * .22), (int) (S * .56), (int) (S * .56));
        g.setColor(Color.WHITE);
        g.fillOval((int) (S * .42), (int) (S * .42), (int) (S * .16), (int) (S * .16));
        g.dispose();
        return pixels(b);
    }

    /** A white ring on a dark plate. */
    private static int[] ring() {
        BufferedImage b = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = canvas(b);
        g.setColor(new Color(0x1E2A38));
        g.fillRect(0, 0, S, S);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(S * .1f));
        g.drawOval((int) (S * .26), (int) (S * .26), (int) (S * .48), (int) (S * .48));
        g.dispose();
        return pixels(b);
    }

    /** Full-bleed art with no logo to lift out, like a game. */
    private static int[] picture() {
        BufferedImage b = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = canvas(b);
        Random r = new Random(5);
        for (int y = 0; y < S; y++) {
            g.setColor(new Color(220 - y, 90 + y / 2, 40 + y));
            g.drawLine(0, y, S, y);
        }
        for (int i = 0; i < 40; i++) {
            g.setColor(new Color(r.nextInt(256), r.nextInt(256), r.nextInt(256)));
            int d = 10 + r.nextInt(40);
            g.fillOval(r.nextInt(S), r.nextInt(S), d, d);
        }
        g.dispose();
        return pixels(b);
    }

    /** A logo on nothing at all: a red star. */
    private static int[] outline() {
        BufferedImage b = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = canvas(b);
        Polygon star = new Polygon();
        for (int i = 0; i < 10; i++) {
            double a = -Math.PI / 2 + i * Math.PI / 5, r = (i % 2 == 0 ? .36 : .15) * S;
            star.addPoint((int) (S / 2 + Math.cos(a) * r), (int) (S / 2 + Math.sin(a) * r));
        }
        g.setColor(new Color(0xD93030));
        g.fillPolygon(star);
        g.dispose();
        return pixels(b);
    }

    /** One flat colour. */
    private static int[] flat() {
        int[] px = new int[S * S];
        Arrays.fill(px, 0xFF336699);
        return px;
    }

    // ------------------------------------------------------------------ the grid

    private static void grid() {
        Metrics m = new Metrics(720, 1600, 62, 0);
        check(m.cellW == 136 && m.left == 20, "grid columns sit where the Realme ones do");
        check(m.top == 120 && m.cellH == 189, "grid rows: top " + m.top + ", pitch " + m.cellH);
        check(m.icon == 106 && m.iconTop == 17 && m.text == 16 && m.gap == 28 && m.pad == 10, "icon and name sizes");
        check(m.dockTop == 1434 && m.dotsY == 1321, "dock and dots: " + m.dockTop + ", " + m.dotsY);
        Metrics big = new Metrics(1080, 2400, 90, 0);
        check(big.cellW == 204 && big.left == 30 && big.icon == 159, "scales up with the screen");
        check(big.top + 6 * big.cellH <= big.dotsY, "rows end above the dots");
        Metrics buttons = new Metrics(720, 1600, 62, 130);
        check(buttons.dockTop + buttons.icon <= 1600 - 130, "three-button navigation leaves room");
    }

    // ------------------------------------------------------------------ choosing widgets

    private static Pick.Option option(String pkg, String label, int w, int h) { return new Pick.Option(pkg, pkg, label, w, h, label); }

    private static void widgets() {
        List<Pick.Option> all = new ArrayList<>();
        all.add(option("com.google.android.deskclock", "Digital clock", 250, 110));
        all.add(option("org.arceas.semester", "Semester 1", 250, 110));
        check(Pick.choose("semester", all) == null, "the stock clock is not the semester clock");
        all.add(option("org.arceas.semclock", "Semester clock", 110, 56));
        check(Pick.choose("semester", all).label.equals("Semester clock"), "finds the semester clock");
        List<Pick.Option> other = new ArrayList<>();
        other.add(option("in.arceas.fixture", "Semester clock", 110, 56));
        check(Pick.choose("semester", other) != null, "finds it by name too");

        List<Pick.Option> google = new ArrayList<>();
        google.add(option("com.google.android.googlequicksearchbox", "Lens search", 250, 56));
        google.add(option("com.google.android.googlequicksearchbox", "Search", 250, 56));
        google.add(option("com.example.notes", "Search", 250, 56));
        check(Pick.choose("search", google).label.equals("Search")
                && Pick.choose("search", google).pkg.startsWith("com.google"), "finds the Google search bar");

        List<Pick.Option> mail = new ArrayList<>();
        mail.add(option("com.google.android.gm", "Gmail", 110, 110));
        mail.add(option("com.google.android.gm", "Gmail list", 250, 250));
        check(Pick.choose("gmail", mail).label.equals("Gmail list"), "takes the biggest Gmail widget");
        check(Pick.choose("whatsapp", mail) == null, "no WhatsApp, no widget");
        List<Pick.Option> time = new ArrayList<>();
        time.add(option("com.google.android.apps.wellbeing", "Screen time", 110, 110));
        check(Pick.choose("screentime", time) != null, "finds screen time");
        check(Pick.choose("nothing", time) == null, "unknown names find nothing");

        for (Pick.Want a : Pick.SETUP) {
            check(a.x + a.w <= Metrics.COLS && a.y + a.h <= Metrics.ROWS && a.page >= 0 && a.page < Metrics.PAGES, a.key + " fits");
            for (Pick.Want b : Pick.SETUP) {
                boolean same = a == b || a.page != b.page;
                boolean apart = a.x + a.w <= b.x || b.x + b.w <= a.x || a.y + a.h <= b.y || b.y + b.h <= a.y;
                check(same || apart, a.key + " and " + b.key + " do not overlap");
            }
        }
    }

    /** The widget panel's grouping, and how a widget's size and a dragged edge turn into cells. */
    private static void picker() {
        List<Pick.Option> all = new ArrayList<>();
        all.add(new Pick.Option("com.b.app", "Bravo", "Zeta widget", 100, 100, null));
        all.add(new Pick.Option("com.a.app", "alpha", "Beta", 100, 100, null));
        all.add(new Pick.Option("com.b.app", "Bravo", "Alpha widget", 100, 100, null));
        all.add(new Pick.Option("com.a.app", "alpha", "Aardvark", 100, 100, null));
        List<Pick.Group> groups = Pick.group(all);
        check(groups.size() == 2, "two apps make two groups");
        check(groups.get(0).app.equals("alpha") && groups.get(1).app.equals("Bravo"), "apps go A to Z, whatever the case");
        check(groups.get(0).options.size() == 2 && groups.get(0).options.get(0).label.equals("Aardvark"), "an app's widgets go A to Z");
        check(groups.get(1).options.get(0).label.equals("Alpha widget"), "the other app's widgets too");
        check(Pick.group(new ArrayList<>()).isEmpty(), "no widgets, no groups");

        check(Pick.cells(1, 136, 10, 5) == 1, "a tiny widget takes one cell");
        check(Pick.cells(0, 136, 10, 5) == 1, "no size at all still takes one");
        check(Pick.cells(250, 136, 10, 5) == 2, "250 px and its margins fit two cells of 136");
        check(Pick.cells(300, 136, 10, 5) == 3, "300 px needs three");
        check(Pick.cells(9999, 136, 10, 5) == 5, "never more than the grid is wide");

        check(Pick.snap(0, 40, 136, 1, 5) == 1, "a finger left of the grid stops at the lowest line");
        check(Pick.snap(176, 40, 136, 0, 5) == 1, "a finger on a line takes that line");
        check(Pick.snap(400, 40, 136, 0, 5) == 3, "between lines it takes the nearer one");
        check(Pick.snap(9999, 40, 136, 0, 5) == 5, "far right stops at the last line");
        check(Pick.snap(300, 40, 136, 3, 2) == 3, "when the limits cross, the lower one wins");
    }
}
