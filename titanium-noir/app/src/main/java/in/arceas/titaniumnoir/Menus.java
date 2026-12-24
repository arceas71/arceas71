package in.arceas.titaniumnoir;

import android.appwidget.AppWidgetProviderInfo;
import android.content.pm.ShortcutInfo;
import android.graphics.Rect;
import android.view.View;
import android.widget.GridLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONObject;

/** Every card that opens over the launcher, and what its buttons do. */
final class Menus {
    private final MainActivity a;
    private final Metrics m;
    /** The card showing, a Sheet or a Popup, and how to close it. */
    private Object current;
    private Runnable closer;

    Menus(MainActivity a, Metrics m) {
        this.a = a;
        this.m = m;
    }

    boolean any() { return current != null; }

    void close() {
        if (closer != null) closer.run();
    }

    private Sheet open(Rect anchor, float width) {
        close();
        Sheet[] self = new Sheet[1];
        self[0] = new Sheet(a, m, anchor, width, () -> {
            if (current == self[0]) {
                current = null;
                closer = null;
            }
        });
        current = self[0];
        closer = self[0]::dismiss;
        return self[0];
    }

    /** A card beside a held app, the way the Realme home screen shows one. */
    private Popup pop(View from, Rect fallback) {
        close();
        Popup[] self = new Popup[1];
        self[0] = new Popup(a, m, from, fallback, () -> {
            if (current == self[0]) {
                current = null;
                closer = null;
            }
        });
        current = self[0];
        closer = self[0]::dismiss;
        return self[0];
    }

    private void show(Sheet s) { s.show(a.root); }

    private void show(Popup p) { p.show(a.root); }

    // ------------------------------------------------------------------ items on the home screen

    void item(JSONObject o) {
        String t = o.optString("t");
        Rect at = a.home.rect(o);
        if (t.equals("app")) {
            Icons.App app = a.app(o.optString("key"));
            if (app == null) return;
            show(shortcuts(pop(a.home.viewOf(o), at), app)
                    .row(Glyph.INFO, "App info", () -> a.info(app))
                    .row(Glyph.TRASH, "Uninstall", () -> a.uninstall(app))
                    .row(Glyph.REMOVE, "Remove from home", () -> remove(o)));
        } else if (t.equals("folder")) {
            show(pop(a.home.viewOf(o), at)
                    .row(Glyph.EDIT, "Rename", () -> rename(o))
                    .row(Glyph.REMOVE, "Remove folder", () -> remove(o)));
        } else if (t.equals("widget")) {
            show(pop(null, at)
                    .row(Glyph.RESIZE, "Resize", () -> resize(o))
                    .row(Glyph.REMOVE, "Remove", () -> remove(o)));
        } else {
            show(pop(null, at)
                    .row(Glyph.WIDGET, "Use my own widget", a.widgets::setup)
                    .row(Glyph.REMOVE, "Remove", () -> remove(o)));
        }
    }

    private void remove(JSONObject o) {
        if (Store.is(o, "widget")) a.widgets.forget(o.optInt("id"));
        a.store.remove(o);
        a.home.rebuild();
    }

    private String widgetName(JSONObject o) {
        AppWidgetProviderInfo info = a.widgets.manager.getAppWidgetInfo(o.optInt("id"));
        return info == null ? "Widget" : info.loadLabel(a.getPackageManager());
    }

    // ------------------------------------------------------------------ apps

    /** The app's own shortcuts, if it has any, above the rest of its menu. */
    private Popup shortcuts(Popup p, Icons.App app) {
        List<ShortcutInfo> own = a.shortcuts(app);
        for (ShortcutInfo x : own) p.row(Glyph.OPEN, a.shortcutIcon(x), String.valueOf(x.getShortLabel()), () -> a.startShortcut(x));
        return own.isEmpty() ? p : p.divider();
    }

    /** An app held in the drawer, shown lit beside its card. */
    void app(String key, View from) {
        Icons.App app = a.app(key);
        if (app == null) return;
        show(shortcuts(pop(from, null), app)
                .row(Glyph.ADD, "Add to home", () -> a.addToHome(app))
                .row(Glyph.INFO, "App info", () -> a.info(app))
                .row(Glyph.TRASH, "Uninstall", () -> a.uninstall(app)));
    }

    /** An app held inside a folder. */
    void folderApp(JSONObject folder, String key) {
        Icons.App app = a.app(key);
        if (app == null) return;
        show(pop(null, null)
                .row(Glyph.OPEN, "Take out of folder", () -> {
                    a.store.leave(folder, key);
                    a.addToHome(app);
                })
                .row(Glyph.INFO, "App info", () -> a.info(app)));
    }

    // ------------------------------------------------------------------ folders

    void folder(JSONObject f) {
        List<Icons.App> members = a.members(f);
        if (members.isEmpty()) return;
        Sheet s = open(null, 560).from(a.home.rect(f)).title(f.optString("name"));
        GridLayout grid = new GridLayout(a);
        grid.setColumnCount(3);
        grid.setPadding(m.px(10), m.px(4), m.px(10), m.px(6));
        for (Icons.App app : members) {
            Tile t = new Tile(a);
            t.show(app, null, app.label, m.px(84), m.px(12), m.px(15), m.px(24));
            t.setOnClickListener(v -> {
                s.dismiss();
                a.launch(app, v);
            });
            t.setOnLongClickListener(v -> {
                s.dismiss();
                a.dnd.lift(f, app, t);
                return true;
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = m.px(166);
            lp.height = m.px(146);
            grid.addView(t, lp);
        }
        s.add(grid).row("Rename", () -> rename(f));
        show(s);
    }

    private void rename(JSONObject f) {
        Sheet s = open(null, 540).title("Folder name").input(f.optString("name"), "Name");
        s.buttons("Cancel", null, "Save", () -> {
            String name = s.text().trim();
            if (name.isEmpty()) return;
            Store.set(f, "name", name);
            a.store.save();
            a.home.rebuild();
        });
        show(s);
    }

    // ------------------------------------------------------------------ widgets

    private void resize(JSONObject o) {
        Sheet s = open(null, 520).title("Widget size");
        s.stepper("Width", o.optInt("w"), by -> grow(o, true, by));
        s.stepper("Height", o.optInt("h"), by -> grow(o, false, by));
        s.row("Done", null);
        show(s);
    }

    private int grow(JSONObject o, boolean width, int by) {
        int p = o.optInt("p"), x = o.optInt("x"), y = o.optInt("y"), w = o.optInt("w"), h = o.optInt("h");
        int nw = width ? w + by : w, nh = width ? h : h + by;
        if (nw >= 1 && nh >= 1 && a.store.free(p, x, y, nw, nh, o)) {
            Store.set(o, "w", nw);
            Store.set(o, "h", nh);
            a.store.save();
            a.home.rebuild();
            return width ? nw : nh;
        }
        return width ? w : h;
    }

    /** Every widget the phone has, to pick one from. */
    void widgets() {
        List<Pick.Option> all = new ArrayList<>(a.widgets.installed());
        Collections.sort(all, (x, y) -> (x.app + x.label).compareToIgnoreCase(y.app + y.label));
        Sheet s = open(null, 600).title("Add a widget").scroll(a.metrics.h / m.u * .56f);
        for (Pick.Option o : all) {
            AppWidgetProviderInfo info = (AppWidgetProviderInfo) o.handle;
            int cols = Math.max(1, Math.min(Metrics.COLS, (info.minWidth + 2 * m.pad + m.cellW - 1) / m.cellW));
            int rows = Math.max(1, Math.min(4, (info.minHeight + 2 * m.pad + m.cellH - 1) / m.cellH));
            s.item(info.loadIcon(a, 0), o.label, o.app + "  " + cols + " by " + rows,
                    () -> a.widgets.add(info.provider, new Pick.Want("", a.home.page(), -1, -1, cols, rows), false));
        }
        show(s);
    }

    // ------------------------------------------------------------------ settings and first run

    void settings() {
        show(open(null, 540).title("Titanium Noir")
                .row("Set up my widgets", a::beginSetup)
                .row("Add a widget", this::widgets)
                .row("Icon brightness", this::brightness)
                .row("Make this my home app", a::becomeHome)
                .row("Wallpaper", a::wallpaper)
                .row("Redraw icons", a::redraw));
    }

    /** How bright the icons are: the first look, one in between, or the brightest. */
    private void brightness() {
        String[] names = {"Deep", "Balanced", "Bright"};
        Sheet s = open(null, 540).title("Icon brightness");
        for (int i = 0; i < names.length; i++) {
            int level = i;
            s.row(names[i] + (level == a.level() ? "  (now)" : ""), () -> a.level(level));
        }
        show(s);
    }

    void welcome() {
        show(open(null, 560).title("Titanium Noir")
                .note("Make this your home screen and bring in your widgets: clock, search, Gmail and WhatsApp.")
                .buttons("Later", null, "Set up", a::beginSetup));
    }
}
