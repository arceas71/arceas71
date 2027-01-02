package in.arceas.titaniumnoir;

import android.appwidget.AppWidgetProviderInfo;
import android.content.pm.ShortcutInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.widget.ImageView;
import java.util.List;
import org.json.JSONObject;

/** Every card that opens over the launcher, and what its buttons do. */
final class Menus {
    private final MainActivity a;
    private final Metrics m;
    /** The card showing on top (a Sheet, a Popup, the widget panel or a resize frame) and how to close it. */
    private Object current;
    private Runnable closer;
    /** The open folder. It can have a menu over it, when an app in it is held. */
    private FolderView folderCard;

    Menus(MainActivity a, Metrics m) {
        this.a = a;
        this.m = m;
    }

    boolean any() { return current != null || folderCard != null; }

    /** Backs out of the card on top: its own, or else the open folder. */
    void close() {
        if (closer != null) closer.run();
        else if (folderCard != null) folderCard.dismiss(false);
    }

    /** Puts every card away, the folder too. */
    void closeAll() {
        closeCurrent();
        if (folderCard != null) folderCard.dismiss(false);
    }

    private void closeCurrent() {
        if (closer != null) closer.run();
    }

    private Runnable gone(Object card) {
        return () -> {
            if (current == card) {
                current = null;
                closer = null;
            }
        };
    }

    private Sheet open(Rect anchor, float width) {
        closeCurrent();
        Sheet[] self = new Sheet[1];
        self[0] = new Sheet(a, m, anchor, width, () -> gone(self[0]).run());
        current = self[0];
        closer = self[0]::dismiss;
        return self[0];
    }

    /** A card beside a held app, the way the Realme home screen shows one. */
    private Popup pop(View from, Rect fallback) {
        closeCurrent();
        Popup[] self = new Popup[1];
        self[0] = new Popup(a, m, from, fallback, () -> gone(self[0]).run());
        current = self[0];
        closer = self[0]::dismiss;
        return self[0];
    }

    private void show(Sheet s) { s.show(a.root); }

    /** @param lit whether the held app is shown lit beside the card (when the finger is up) or the system's picture stands in */
    private void show(Popup p, boolean lit) {
        p.show(a.root, lit);
        a.bin.bringToFront(); // the Remove button stays bright above the dimmed screen
    }

    /** The finger is up: the app held beside the card is shown lit. */
    void lit() {
        if (current instanceof Popup) ((Popup) current).lit();
    }

    /** What was held is being carried off: its card goes, and the place it came from stays empty. */
    void carry() {
        if (current instanceof Popup) ((Popup) current).dismiss(false);
    }

    void closeFolder(boolean quick) {
        if (folderCard != null) folderCard.dismiss(quick);
    }

    // ------------------------------------------------------------------ items on the home screen

    /**
     * The card of an item that was held. Widgets, the clock and the search bar have none: they are picked up, and
     * a widget shows its resize frame once it is let go. Returns whether a card was opened.
     */
    boolean item(JSONObject o, boolean lit) {
        String t = o.optString("t");
        Rect at = a.home.rect(o);
        if (t.equals("app")) {
            Icons.App app = a.app(o.optString("key"));
            if (app == null) return false;
            show(shortcuts(pop(a.home.viewOf(o), at), app)
                    .row(Glyph.INFO, "App info", () -> a.info(app))
                    .row(Glyph.TRASH, "Uninstall", () -> a.uninstall(app))
                    .row(Glyph.REMOVE, "Remove from home", () -> remove(o)), lit);
            return true;
        }
        if (t.equals("folder")) {
            show(pop(a.home.viewOf(o), at)
                    .row(Glyph.EDIT, "Rename", () -> rename(o))
                    .row(Glyph.REMOVE, "Remove folder", () -> remove(o)), lit);
            return true;
        }
        return false;
    }

    private void remove(JSONObject o) {
        if (Store.is(o, "widget")) a.widgets.forget(o.optInt("id"));
        a.store.remove(o);
        a.home.rebuild();
    }

    /** The frame round a widget that was held and let go, to resize it. */
    void resizer(JSONObject o) {
        AppWidgetProviderInfo info = a.widgets.manager.getAppWidgetInfo(o.optInt("id"));
        closeCurrent();
        Resizer[] self = new Resizer[1];
        self[0] = new Resizer(a, a, m, o, info, () -> gone(self[0]).run());
        current = self[0];
        closer = self[0]::dismiss;
        self[0].show(a.root);
        a.bin.bringToFront();
    }

    // ------------------------------------------------------------------ apps

    /** The app's own shortcuts, if it has any, above the rest of its menu. */
    private Popup shortcuts(Popup p, Icons.App app) {
        List<ShortcutInfo> own = a.shortcuts(app);
        for (ShortcutInfo x : own) p.row(Glyph.OPEN, a.shortcutIcon(x), String.valueOf(x.getShortLabel()), () -> a.startShortcut(x));
        return own.isEmpty() ? p : p.divider();
    }

    /** An app held in the drawer. */
    boolean app(String key, View from, boolean lit) {
        Icons.App app = a.app(key);
        if (app == null) return false;
        show(shortcuts(pop(from, null), app)
                .row(Glyph.ADD, "Add to home", () -> a.addToHome(app))
                .row(Glyph.INFO, "App info", () -> a.info(app))
                .row(Glyph.TRASH, "Uninstall", () -> a.uninstall(app)), lit);
        return true;
    }

    /** An app held inside a folder: its card opens over the folder. */
    boolean folderApp(JSONObject folder, String key, View from, boolean lit) {
        Icons.App app = a.app(key);
        if (app == null) return false;
        show(pop(from, null)
                .row(Glyph.OPEN, "Take out of folder", () -> {
                    closeFolder(true);
                    a.store.leave(folder, key);
                    a.addToHome(app);
                })
                .row(Glyph.INFO, "App info", () -> a.info(app))
                .row(Glyph.TRASH, "Uninstall", () -> a.uninstall(app)), lit);
        return true;
    }

    // ------------------------------------------------------------------ folders

    /** Opens a folder in the middle of the screen, growing out of its icon. */
    void folder(JSONObject f) {
        List<Icons.App> members = a.members(f);
        if (members.isEmpty()) return;
        closeCurrent();
        if (folderCard != null) folderCard.dismiss(true);
        Rect origin = a.home.iconOnScreen(a.home.viewOf(f));
        if (origin == null) origin = a.home.rect(f);
        FolderView[] self = new FolderView[1];
        self[0] = new FolderView(a, m, f, members, origin, () -> {
            if (folderCard == self[0]) folderCard = null;
        });
        folderCard = self[0];
        self[0].show(a.root);
        a.bin.bringToFront();
    }

    void rename(JSONObject f) {
        Sheet s = open(null, 540).title("Folder name").input(f.optString("name"), "Name");
        s.buttons("Cancel", null, "Save", () -> {
            String name = s.text().trim();
            if (name.isEmpty()) return;
            Store.set(f, "name", name);
            a.store.save();
            a.home.rebuild();
            if (folderCard != null) folderCard.retitle();
        });
        show(s);
    }

    // ------------------------------------------------------------------ widgets

    /** Every widget the phone has, by app, with a picture of each. */
    void widgets() {
        closeCurrent();
        WidgetPanel[] self = new WidgetPanel[1];
        self[0] = new WidgetPanel(a, m, Pick.group(a.widgets.installed()), () -> gone(self[0]).run());
        current = self[0];
        closer = self[0]::dismiss;
        self[0].show(a.root);
    }

    // ------------------------------------------------------------------ settings and first run

    /** The version of this build, so it is easy to see which one is installed. */
    private String version() {
        try {
            return " " + a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    void settings() {
        show(open(null, 580).title("Titanium Noir" + version())
                .row(Glyph.WIDGET, "Set up my widgets", a::beginSetup)
                .row(Glyph.PALETTE, "Icon style", this::iconStyle)
                .row(Glyph.DROP, "Accent colour", this::accents)
                .row(Glyph.SWIPE, "Page effect", this::effects)
                .row(Glyph.HOME, "Make this my home app", a::becomeHome)
                .row(Glyph.IMAGE, "Wallpaper", a::wallpaper)
                .row(Glyph.REFRESH, "Redraw icons", a::redraw));
    }

    /** How the icons look: the coloured anodized plates, polished titanium, darker ones, or the apps' own colours. */
    void iconStyle() {
        int[] order = {Render.ANODIZED, Render.BRIGHT, Render.BALANCED, Render.DEEP, Render.ORIGINAL};
        String[] names = {"Anodized", "Titanium", "Smoky", "Obsidian", "Original"};
        int now = 0;
        for (int i = 0; i < order.length; i++) if (order[i] == a.level()) now = i;
        Sheet s = open(null, 680).title("Icon style");
        ImageView[] pictures = s.strip(names, now, i -> a.level(order[i]));
        preview(pictures, order);
        show(s);
    }

    /** Draws a made-up app in each style, away from the screen's thread, and puts the pictures in as they are ready. */
    private void preview(ImageView[] pictures, int[] levels) {
        Thread t = new Thread(() -> {
            int[][] art = sample();
            for (int i = 0; i < pictures.length; i++) {
                Bitmap b = Bitmap.createBitmap(Render.tile(Icons.SIZE, art[0], art[1], levels[i]), Icons.SIZE, Icons.SIZE,
                        Bitmap.Config.ARGB_8888);
                ImageView v = pictures[i];
                v.post(() -> v.setImageBitmap(b));
            }
        }, "style-preview");
        t.setDaemon(true);
        t.start();
    }

    /** A blue app with a white speech bubble: its whole picture, and the bubble alone. */
    private static int[][] sample() {
        int n = Icons.SIZE;
        Bitmap back = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888), front = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Canvas b = new Canvas(back), f = new Canvas(front);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, n, n, 0xFF4D92FF, 0xFF2250D4, Shader.TileMode.CLAMP));
        b.drawRect(0, 0, n, n, p);
        p.setShader(null);
        p.setColor(0xFFFFFFFF);
        RectF bubble = new RectF(n * .3f, n * .32f, n * .7f, n * .62f);
        Path tail = new Path();
        tail.moveTo(n * .38f, n * .58f);
        tail.lineTo(n * .36f, n * .72f);
        tail.lineTo(n * .5f, n * .6f);
        tail.close();
        f.drawRoundRect(bubble, n * .09f, n * .09f, p);
        f.drawPath(tail, p);
        b.drawBitmap(front, 0, 0, null);
        int[] art = new int[n * n], fg = new int[n * n];
        back.getPixels(art, 0, n, 0, 0, n, n);
        front.getPixels(fg, 0, n, 0, 0, n, n);
        return new int[][]{art, fg};
    }

    /** The colour the menus, the dots and the highlights are drawn in. The launcher starts again to use it. */
    private void accents() {
        Sheet s = open(null, 680).title("Accent colour");
        s.swatches(Ui.HUES, Ui.NAMES, Ui.theme, a::accent);
        show(s);
    }

    /** How the pages move when they turn. */
    private void effects() {
        String[] names = {"Cascade", "Fold", "Slide", "Zoom"};
        String[] notes = {"Each row follows a beat behind", "Pages fold at the seam", "Plain and quick", "Pages shrink and fade"};
        int[] values = {Home.CASCADE, Home.FOLD, Home.SLIDE, Home.ZOOM};
        Sheet s = open(null, 600).title("Page effect");
        for (int i = 0; i < names.length; i++) {
            int effect = values[i];
            s.choice(names[i], notes[i], effect == a.effect(), () -> a.effect(effect));
        }
        show(s);
    }

    void welcome() {
        show(open(null, 560).title("Titanium Noir")
                .note("Make this your home screen and bring in your widgets: clock, search, Gmail and WhatsApp.")
                .buttons("Later", null, "Set up", a::beginSetup));
    }
}
