package in.arceas.titaniumnoir;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Which installed widget is the one wanted, and where each of the usual ones goes. No Android in here. */
final class Pick {
    private Pick() {}

    /** A place a widget should go. A negative x means the first space that fits. */
    static final class Want {
        final String key;
        final int page, x, y, w, h;

        Want(String key, int page, int x, int y, int w, int h) {
            this.key = key;
            this.page = page;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }
    }

    /** The widgets worth setting up first, laid out as on the phone this was made for. */
    static final Want[] SETUP = {
        new Want("semester", 0, 0, 0, 3, 2),
        new Want("search", 0, 0, 4, 5, 1),
        new Want("gmail", 1, 0, 0, 3, 2),
        new Want("whatsapp", 1, 0, 2, 5, 2),
        new Want("screentime", 2, 0, 0, 2, 2),
    };

    /** An installed widget in plain terms, so the choosing can be tested without Android. */
    static final class Option {
        final String pkg, app, label;
        final int width, height;
        final Object handle;

        Option(String pkg, String app, String label, int width, int height, Object handle) {
            this.pkg = pkg;
            this.app = app;
            this.label = label;
            this.width = width;
            this.height = height;
            this.handle = handle;
        }
    }

    /** The widgets of one app, as the picker lists them. */
    static final class Group {
        final String pkg, app;
        final List<Option> options = new ArrayList<>();

        Group(String pkg, String app) {
            this.pkg = pkg;
            this.app = app;
        }
    }

    /** The installed widgets by app, apps A to Z and each app's widgets A to Z. */
    static List<Group> group(List<Option> all) {
        Map<String, Group> by = new LinkedHashMap<>();
        for (Option o : all) {
            Group g = by.get(o.pkg);
            if (g == null) {
                g = new Group(o.pkg, o.app);
                by.put(o.pkg, g);
            }
            g.options.add(o);
        }
        List<Group> out = new ArrayList<>(by.values());
        Collections.sort(out, (x, y) -> x.app.compareToIgnoreCase(y.app));
        for (Group g : out) Collections.sort(g.options, (x, y) -> x.label.compareToIgnoreCase(y.label));
        return out;
    }

    /** How many cells a widget of this size in pixels takes: at least one, at most max, with the space round it counted. */
    static int cells(int size, int cell, int pad, int max) {
        return Math.max(1, Math.min(max, (size + 2 * pad + cell - 1) / cell));
    }

    /** The grid line nearest to a finger position, for lines `cell` apart from `start`, kept between low and high. */
    static int snap(float at, int start, int cell, int low, int high) {
        int line = Math.round((at - start) / (float) cell);
        return Math.max(low, Math.min(Math.max(low, high), line));
    }

    /** Which installed widget is the one asked for, or null. Of equals, the biggest wins. */
    static Option choose(String want, List<Option> all) {
        Option best = null;
        int top = 0;
        for (Option o : all) {
            int s = score(want, o);
            boolean bigger = best != null && (long) o.width * o.height > (long) best.width * best.height;
            if (s > top || (s == top && s > 0 && bigger)) {
                best = o;
                top = s;
            }
        }
        return best;
    }

    static int score(String want, Option o) {
        String label = o.label.toLowerCase(Locale.ROOT);
        switch (want) {
            case "semester":
                if (o.pkg.equals("org.arceas.semclock")) return 100;
                return label.contains("semester") && label.contains("clock") ? 90 : 0;
            case "search":
                if (!o.pkg.equals("com.google.android.googlequicksearchbox")) return 0;
                if (label.equals("search")) return 100;
                return label.contains("search") && !label.contains("lens") ? 60 : 0;
            case "gmail":
                return o.pkg.equals("com.google.android.gm") ? 50 : 0;
            case "whatsapp":
                return o.pkg.equals("com.whatsapp") ? 50 : 0;
            case "screentime":
                if (!o.pkg.endsWith("wellbeing")) return 0;
                return label.contains("screen time") ? 100 : 40;
            default:
                return 0;
        }
    }
}
