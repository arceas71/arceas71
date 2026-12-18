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
        grid();
        widgets();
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
                double[] mean = mean(out);
                check(mean[0] < 125, n + ": dark overall (" + (int) mean[0] + ")");
                check(mean[3] >= mean[1], n + ": cool, blue at least as strong as red");
                check(max(out) >= 150, n + ": has a bright edge to catch the light");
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
}
