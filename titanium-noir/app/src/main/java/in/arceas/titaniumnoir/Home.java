package in.arceas.titaniumnoir;

import android.animation.ValueAnimator;
import android.app.WallpaperManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.content.Context;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** The home screen: three pages that slide, the bottom row, the page dots and what you drag onto them. */
final class Home extends FrameLayout {
    static final int NONE = 0, FREE = 1, JOIN = 2, BAD = 3;
    /**
     * How the pages move when they turn: folding at the seam, plain sliding, receding and fading, or the rows
     * of each page following the finger one after another.
     */
    static final int FOLD = 0, SLIDE = 1, ZOOM = 2, CASCADE = 3;

    private final MainActivity a;
    private final Metrics m;
    private final FrameLayout strip, dock;
    private final Page[] pages = new Page[Metrics.PAGES];
    private final Dots dots;
    private final Hint hint;
    private final EditBar bar;
    private final Motion.Chase glide;
    private final WallpaperManager wallpapers;
    private float position;
    private JSONObject lifted;
    private int effect = CASCADE;
    /**
     * For the cascade: each row of icons is a weight on its own spring that follows the page, so the lower
     * the row the later it arrives. They are set going by position() and come to rest a moment after the page.
     */
    private final Spring.Mass[] rows = new Spring.Mass[Metrics.ROWS];
    private final Choreographer.FrameCallback beat = this::frame;
    private boolean beating;
    private long beatAt;
    private float seen;
    /** The page that was last settled on, so a glint and a tick come only when it changes. */
    private int settled;
    /** True while the pages are moving, so each is drawn once and then only slid about. */
    private boolean layered;
    /** Editing the home screen (after a long press on empty space): 0 not, 1 fully, and the move between. */
    private boolean editOn;
    private float editK;
    private ValueAnimator editing;
    private float sentOffset = -1f;
    private long sentAt;

    /** A page of the home screen. Fading one does not need a see-through copy of everything on it. */
    private static final class Page extends FrameLayout {
        Page(Context c) { super(c); }

        @Override public boolean hasOverlappingRendering() { return false; }
    }

    Home(MainActivity a, Metrics m) {
        super(a);
        this.a = a;
        this.m = m;
        glide = new Motion.Chase(a);
        for (int i = 0; i < rows.length; i++) rows[i] = new Spring.Mass(Spring.rowStiffness(i), Spring.ROW_RATIO);
        wallpapers = WallpaperManager.getInstance(a);
        strip = new FrameLayout(a);
        strip.setClipChildren(false); // the cascade moves icons past the edge of their page, and they must not be cut there
        addView(strip, new LayoutParams(m.w * Metrics.PAGES, -1));
        for (int i = 0; i < pages.length; i++) {
            pages[i] = new Page(a);
            LayoutParams lp = new LayoutParams(m.w, -1);
            lp.leftMargin = i * m.w;
            strip.addView(pages[i], lp);
        }
        dock = new FrameLayout(a);
        addView(dock, new LayoutParams(-1, -1));
        dots = new Dots(a, m, Metrics.PAGES);
        LayoutParams dp = new LayoutParams(m.px(200), m.px(24), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        dp.topMargin = m.dotsY - m.px(12);
        addView(dots, dp);
        hint = new Hint();
        addView(hint, new LayoutParams(-1, -1));
        bar = new EditBar(a, m, new EditBar.Tools() {
            @Override public void widgets() {
                edit(false);
                a.menus.widgets();
            }

            @Override public void wallpaper() {
                edit(false);
                a.wallpaper();
            }

            @Override public void icons() {
                edit(false);
                a.menus.iconStyle();
            }

            @Override public void settings() {
                edit(false);
                a.menus.settings();
            }
        });
        addView(bar, new LayoutParams(-1, -1));
    }

    // ------------------------------------------------------------------ pages

    float position() { return position; }

    int page() { return Math.round(Math.max(0, Math.min(Metrics.PAGES - 1, position))); }

    void effect(int e) {
        effect = e;
        snap(position);
        position(position);
    }

    int effect() { return effect; }

    /**
     * Slides the pages to p. The strip follows the finger exactly. On top of that each page takes a pose that
     * depends on how far it is from the middle: folded at the seam like the pages of a book (the default),
     * not at all (slide), or smaller and fainter (zoom).
     */
    void position(float p) {
        position = p;
        strip.setTranslationX(-p * m.w);
        dots.position(Math.max(0, Math.min(Metrics.PAGES - 1, p)));
        for (int i = 0; i < pages.length; i++) {
            Page page = pages[i];
            float o = i - p, d = Math.min(1f, Math.abs(o)), scale = 1f, tilt = 0f, alpha = 1f, pivot = m.w / 2f;
            if (effect == FOLD) {
                scale = 1f - .05f * d;
                tilt = 24f * Math.max(-1f, Math.min(1f, o));
                pivot = o < 0 ? m.w : 0f;
            } else if (effect == ZOOM) {
                scale = 1f - .14f * d;
                alpha = 1f - .45f * d;
            } else if (effect == CASCADE) {
                scale = 1f - .035f * d;
                alpha = 1f - .4f * d;
            }
            scale *= 1f - .07f * editK;
            page.setPivotX(pivot);
            page.setPivotY(m.h / 2f);
            page.setScaleX(scale);
            page.setScaleY(scale);
            page.setRotationY(tilt);
            page.setAlpha(alpha);
            page.setTranslationY(-m.px(34) * editK);
        }
        slideWallpaper(p, false);
        if (effect == CASCADE && p != seen) {
            if (Math.abs(p - seen) > .6f) snap(p); // a jump, not a swipe: nobody is following it
            else kick();
        }
        seen = p;
    }

    /** Puts every row at the page at once, with no lag. */
    private void snap(float p) {
        for (Spring.Mass r : rows) {
            r.x = p;
            r.v = 0f;
            r.target = p;
        }
        lag();
    }

    /** Starts the rows chasing the page if they are not already. */
    private void kick() {
        if (beating) return;
        beating = true;
        beatAt = 0;
        Choreographer.getInstance().postFrameCallback(beat);
    }

    private void frame(long nanos) {
        if (!beating) return;
        float slow = Motion.speed(a);
        float dt = beatAt == 0 ? 1 / 60f : Math.min(.05f, (nanos - beatAt) / 1e9f);
        beatAt = nanos;
        boolean rest = true;
        for (Spring.Mass r : rows) {
            r.target = position;
            if (slow <= 0f) {
                r.x = position;
                r.v = 0f;
            } else if (!r.advance(dt / slow)) {
                rest = false;
            }
        }
        lag();
        if (rest) beating = false;
        else Choreographer.getInstance().postFrameCallback(beat);
    }

    /** Moves each icon sideways by how far its row is behind the page. */
    private void lag() {
        for (Page page : pages) {
            for (int i = 0; i < page.getChildCount(); i++) {
                View v = page.getChildAt(i);
                float by = effect == CASCADE ? (position - rows[rowOf(v)].x) * m.w : 0f;
                if (v.getTranslationX() != by) v.setTranslationX(by);
            }
        }
    }

    /** The row of the grid an item is on; a tall widget counts as its middle row. */
    private int rowOf(View v) {
        Object tag = v.getTag();
        if (!(tag instanceof JSONObject)) return 0;
        JSONObject o = (JSONObject) tag;
        return Math.max(0, Math.min(Metrics.ROWS - 1, o.optInt("y") + (Math.max(1, o.optInt("h")) - 1) / 2));
    }

    @Override protected void onDetachedFromWindow() {
        beating = false;
        Choreographer.getInstance().removeFrameCallback(beat);
        super.onDetachedFromWindow();
    }

    /** While the pages move each is drawn once into its own layer, so turning them costs little. */
    private void swiping(boolean on) {
        on &= effect != CASCADE; // the rows move on their own, so a page would be drawn again each frame anyway
        if (on == layered) return;
        layered = on;
        for (Page page : pages) page.setLayerType(on ? LAYER_TYPE_HARDWARE : LAYER_TYPE_NONE, null);
    }

    /** A swipe has taken hold of the pages. */
    void grab() {
        stop();
        swiping(true);
    }

    /**
     * The wallpaper drifts a little with the pages, as it does on the stock home screen. Telling the system
     * costs a call across processes, so while the pages move it is done a few times a second, not every frame.
     */
    private void slideWallpaper(float p, boolean now) {
        IBinder window = getWindowToken();
        if (window == null) return;
        float offset = Math.max(0f, Math.min(1f, p / (Metrics.PAGES - 1)));
        long time = SystemClock.uptimeMillis();
        if (!now && (Math.abs(offset - sentOffset) < .004f || time - sentAt < 33)) return;
        if (offset == sentOffset) return;
        sentOffset = offset;
        sentAt = time;
        try {
            wallpapers.setWallpaperOffsets(window, offset, .5f);
        } catch (RuntimeException ignored) {
            // a wallpaper that cannot move is fine
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        try {
            wallpapers.setWallpaperOffsetSteps(1f / (Metrics.PAGES - 1), 1f);
        } catch (RuntimeException ignored) {
            // see slideWallpaper
        }
        slideWallpaper(position, true);
    }

    void goTo(int target, boolean animate) { goTo(target, animate, 0f); }

    /** @param velocity how fast the pages were moving, in pages a second, so a flick carries on into the move */
    void goTo(int target, boolean animate, float velocity) {
        stop();
        target = Math.max(0, Math.min(Metrics.PAGES - 1, target));
        if (!animate || target == position) {
            position(target);
            snap(target);
            slideWallpaper(target, true);
            swiping(false);
            settled = target;
            return;
        }
        swiping(true);
        if ((target - position) * velocity < 0) velocity = 0; // a speed that disagrees with the move is not trusted
        glide.start(position, target, Math.max(-8f, Math.min(8f, velocity)), 320f, .9f, this::position, () -> {
            slideWallpaper(position, true);
            swiping(false);
            if (page() != settled) { // a new page: a tick under the finger, and a glint over its icons
                settled = page();
                Ui.tick(this);
                shine(page());
            }
        });
    }

    /** Brings any move to a halt and puts everything at rest where it is. */
    void stop() {
        glide.stop();
        for (FrameLayout p : pages) p.animate().cancel();
        dock.animate().cancel();
        applyEdit();
        position(position);
    }

    // ------------------------------------------------------------------ editing

    boolean editing() { return editOn; }

    void edit(boolean on) { edit(on, true); }

    /** Enters or leaves the editing state: the pages shrink a little and the bottom row gives way to the tools. */
    void edit(boolean on, boolean animate) {
        if (on == editOn) return;
        editOn = on;
        android.util.Log.i("TitaniumNoir", on ? "editing the home screen" : "done editing the home screen");
        if (editing != null) editing.cancel();
        if (!animate || Motion.speed(a) <= 0f) {
            editK = on ? 1f : 0f;
            applyEdit();
            position(position);
            return;
        }
        editing = ValueAnimator.ofFloat(editK, on ? 1f : 0f);
        editing.setDuration(on ? 380 : 260);
        editing.setInterpolator(Motion.OUT);
        editing.addUpdateListener(v -> {
            editK = (Float) v.getAnimatedValue();
            applyEdit();
            position(position);
        });
        editing.start();
    }

    private void applyEdit() {
        dock.setTranslationY(editK * m.px(140));
        dock.setAlpha(1f - editK);
        bar.show(editK);
    }

    /**
     * Plays when the home screen comes back after an app: the icons pop back in a row at a time, from the top,
     * the bottom row follows, and a glint runs over them as they settle.
     */
    void enter() {
        android.util.Log.i("TitaniumNoir", "welcome back");
        FrameLayout page = pages[page()];
        dock.animate().cancel();
        for (int i = 0; i < page.getChildCount(); i++) {
            View v = page.getChildAt(i);
            long delay = rowOf(v) * 38L;
            arrive(v, delay, m.px(34));
            if (v instanceof Tile) ((Tile) v).shine(delay + 380 + column(v) * 30L);
        }
        for (int i = 0; i < dock.getChildCount(); i++) {
            View v = dock.getChildAt(i);
            if (!(v instanceof Tile)) continue;
            long delay = 150 + column(v) * 36L;
            arrive(v, delay, m.px(44));
            ((Tile) v).shine(delay + 380);
        }
    }

    /** An item comes in from a little low and small, with a bounce, after a wait. */
    private void arrive(View v, long delay, float from) {
        if (Motion.speed(a) <= 0f) return;
        v.animate().cancel();
        if (v instanceof Tile) {
            boolean docked = v.getParent() == dock;
            v.setPivotX(m.cellW / 2f);
            v.setPivotY(docked ? m.icon / 2f : m.iconTop + m.icon / 2f);
        }
        v.setTranslationY(from);
        v.animate().translationY(0f).setStartDelay(delay).setDuration(440).setInterpolator(Motion.OUT).start();
        Motion.pop(v, .78f, 580, delay, .62f);
    }

    private static int column(View v) {
        Object tag = v.getTag();
        return tag instanceof JSONObject ? ((JSONObject) tag).optInt("x") : 0;
    }

    /** A glint runs over the icons of a page, from the top left. */
    void shine(int page) {
        FrameLayout p = pages[Math.max(0, Math.min(pages.length - 1, page))];
        for (int i = 0; i < p.getChildCount(); i++) {
            View v = p.getChildAt(i);
            if (v instanceof Tile) ((Tile) v).shine(rowOf(v) * 45L + column(v) * 28L);
        }
    }

    /** An item that was just put down or added settles in with a little bounce. */
    void pop(JSONObject o) { pop(o, 0); }

    /** @param delay how long to wait first, for when something else is still moving out of the way */
    void pop(JSONObject o, long delay) {
        View v = viewOf(o);
        if (v == null) return;
        if (v instanceof Tile) {
            boolean docked = o.optInt("p") == Metrics.DOCK;
            v.setPivotX(m.cellW / 2f);
            v.setPivotY(docked ? m.icon / 2f : m.iconTop + m.icon / 2f);
        }
        Motion.pop(v, .55f, 460, delay, .6f);
    }

    /** An item that was just put down flies from where the finger let go into its place and settles there. */
    void settle(JSONObject o, float fromX, float fromY) {
        View v = viewOf(o);
        if (v == null) return;
        Rect r = rect(o);
        float dx = fromX - r.exactCenterX(), dy = fromY - r.exactCenterY();
        boolean tile = v instanceof Tile, docked = o.optInt("p") == Metrics.DOCK;
        if (tile) {
            v.setPivotX(m.cellW / 2f);
            v.setPivotY(docked ? m.icon / 2f : m.iconTop + m.icon / 2f);
        }
        float big = tile ? 1.1f : 1.02f;
        Interpolator spring = Motion.spring(.8f);
        ValueAnimator fly = ValueAnimator.ofFloat(0f, 1f);
        fly.setDuration(380);
        fly.addUpdateListener(x -> {
            float k = spring.getInterpolation(x.getAnimatedFraction());
            v.setTranslationX(dx * (1f - k));
            v.setTranslationY(dy * (1f - k));
            float s = big + (1f - big) * k;
            v.setScaleX(s);
            v.setScaleY(s);
        });
        fly.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                v.setTranslationX(0f);
                v.setTranslationY(0f);
                v.setScaleX(1f);
                v.setScaleY(1f);
            }
        });
        v.setTranslationX(dx);
        v.setTranslationY(dy);
        fly.start();
    }

    /** A widget's place or size changed: lays out just that widget again, without making the page over. */
    void reshape(JSONObject o) {
        View v = viewOf(o);
        if (v == null) return;
        int w = Math.max(1, o.optInt("w")), h = Math.max(1, o.optInt("h"));
        LayoutParams lp = (LayoutParams) v.getLayoutParams();
        lp.leftMargin = m.cellLeft(o.optInt("x")) + m.pad;
        lp.topMargin = m.cellTop(o.optInt("y")) + m.pad;
        lp.width = w * m.cellW - 2 * m.pad;
        lp.height = h * m.cellH - 2 * m.pad;
        v.setLayoutParams(lp);
        if (v instanceof WidgetBox) a.widgets.size((WidgetBox) v, lp.width, lp.height);
    }

    /** Where the icon of a view on the home screen really is, in the coordinates of the launcher's own window. */
    Rect iconOnScreen(View v) {
        if (v == null || !v.isAttachedToWindow()) return null;
        int[] at = new int[2], base = new int[2];
        v.getLocationOnScreen(at);
        a.root.getLocationOnScreen(base);
        RectF box = v instanceof Tile ? ((Tile) v).iconBox() : new RectF(0, 0, v.getWidth(), v.getHeight());
        int x = at[0] - base[0], y = at[1] - base[1];
        return new Rect(x + Math.round(box.left), y + Math.round(box.top), x + Math.round(box.right), y + Math.round(box.bottom));
    }

    /** True if (x, y), in screen coordinates, is on a widget of the page showing. */
    boolean onWidget(float x, float y) {
        FrameLayout p = pages[page()];
        float px = x - strip.getTranslationX() - page() * m.w;
        for (int i = 0; i < p.getChildCount(); i++) {
            View v = p.getChildAt(i);
            if (v instanceof WidgetBox && px >= v.getLeft() && px <= v.getRight() && y >= v.getTop() && y <= v.getBottom())
                return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ building

    /** Makes every view again from the saved layout. Widgets are kept, so they do not flicker. */
    void rebuild() {
        for (FrameLayout p : pages) p.removeAllViews();
        dock.removeAllViews();
        View plate = new View(a); // the pane of glass the bottom row sits on
        plate.setBackground(Ui.veil(m.px(40), .72f));
        LayoutParams pp = new LayoutParams(m.w - 2 * m.px(22), m.icon + m.px(44));
        pp.leftMargin = m.px(22);
        pp.topMargin = m.dockTop - m.px(22);
        dock.addView(plate, pp);
        JSONArray items = a.store.items;
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o != null) add(o);
        }
        hint.target(null, NONE);
    }

    /** Redraws icons as they become ready. */
    void refresh() {
        for (FrameLayout p : pages) redraw(p);
        redraw(dock);
    }

    private static void redraw(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) g.getChildAt(i).invalidate();
    }

    private void add(JSONObject o) {
        int p = o.optInt("p"), w = Math.max(1, o.optInt("w")), h = Math.max(1, o.optInt("h"));
        boolean docked = p == Metrics.DOCK;
        if (!docked && (p < 0 || p >= pages.length)) return;
        int x = m.cellLeft(o.optInt("x")), y = docked ? m.dockTop : m.cellTop(o.optInt("y"));
        int width = w * m.cellW, height = docked ? m.icon : h * m.cellH;
        View v;
        switch (o.optString("t")) {
            case "app":
            case "folder":
                v = tile(o, docked);
                break;
            case "widget":
                x += m.pad;
                y += m.pad;
                width -= 2 * m.pad;
                height -= 2 * m.pad;
                v = widget(o, width, height);
                break;
            case "clock":
                v = clock(o);
                break;
            case "search":
                x += m.pad;
                width -= 2 * m.pad;
                height = m.px(81);
                y += (m.cellH - height) / 2;
                v = pill(o);
                break;
            default:
                return;
        }
        if (v == null) return;
        v.setTag(o);
        // A widget's view is kept between rebuilds, so it must be shown again once it is put down.
        v.setVisibility(o == lifted ? INVISIBLE : VISIBLE);
        LayoutParams lp = new LayoutParams(width, height);
        lp.leftMargin = x;
        lp.topMargin = y;
        (docked ? dock : pages[p]).addView(v, lp);
    }

    private Tile tile(JSONObject o, boolean docked) {
        Tile t = new Tile(a);
        float top = docked ? 0 : m.iconTop, text = docked ? 0 : m.text;
        if (o.optString("t").equals("folder")) {
            List<Icons.App> members = a.members(o);
            if (members.isEmpty()) return null;
            t.show(null, members, o.optString("name"), m.icon, top, text, m.gap);
            t.setOnClickListener(v -> a.openFolder(o));
        } else {
            Icons.App app = a.app(o.optString("key"));
            if (app == null) return null;
            t.show(app, null, app.label, m.icon, top, text, m.gap);
            t.setOnClickListener(v -> a.launch(app, v));
        }
        t.setOnLongClickListener(v -> {
            a.dnd.lift(o, t);
            return true;
        });
        return t;
    }

    private View widget(JSONObject o, int width, int height) {
        WidgetBox box = a.widgets.view(o.optInt("id"));
        if (box == null) return null;
        if (box.getParent() instanceof ViewGroup) ((ViewGroup) box.getParent()).removeView(box);
        a.widgets.size(box, width, height);
        box.hold = b -> a.dnd.lift(o, b);
        return box;
    }

    private View clock(JSONObject o) {
        DotClock c = new DotClock(a);
        c.setOnClickListener(v -> a.openClock());
        c.setOnLongClickListener(v -> {
            a.dnd.lift(o, c);
            return true;
        });
        return c;
    }

    /** A search bar that stands in until the real Google one is added. */
    private View pill(JSONObject o) {
        FrameLayout f = new FrameLayout(a);
        f.setBackground(Ui.pill(.85f));
        f.setElevation(m.px(10));
        Glyph glyph = new Glyph(a, Glyph.SEARCH, Ui.accent);
        LayoutParams gp = new LayoutParams(m.px(40), m.px(40), Gravity.CENTER_VERTICAL);
        gp.leftMargin = m.px(26);
        f.addView(glyph, gp);
        TextView t = new TextView(a);
        t.setText("Search");
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px(21));
        t.setTextColor(Ui.soft);
        LayoutParams tp = new LayoutParams(-2, -2, Gravity.CENTER_VERTICAL);
        tp.leftMargin = m.px(84);
        f.addView(t, tp);
        f.setOnClickListener(v -> a.openSearch());
        f.setOnLongClickListener(v -> {
            a.dnd.lift(o, f);
            return true;
        });
        return f;
    }

    /** Called every minute for the stand-in clock. */
    void tick() {
        for (int i = 0; i < pages[0].getChildCount(); i++) pages[0].getChildAt(i).invalidate();
    }

    // ------------------------------------------------------------------ finding things

    /** The view showing an item, or null. */
    View viewOf(JSONObject o) {
        List<ViewGroup> all = new ArrayList<>();
        for (FrameLayout p : pages) all.add(p);
        all.add(dock);
        for (ViewGroup g : all)
            for (int i = 0; i < g.getChildCount(); i++)
                if (g.getChildAt(i).getTag() == o) return g.getChildAt(i);
        return null;
    }

    /** Where an item is on the screen. For apps that is the icon alone. */
    Rect rect(JSONObject o) {
        int p = o.optInt("p"), w = Math.max(1, o.optInt("w")), h = Math.max(1, o.optInt("h"));
        boolean docked = p == Metrics.DOCK, app = o.optString("t").equals("app") || o.optString("t").equals("folder");
        int shift = docked ? 0 : Math.round((p - position) * m.w);
        int x = m.cellLeft(o.optInt("x")) + shift, y = docked ? m.dockTop : m.cellTop(o.optInt("y"));
        if (app) {
            return new Rect(x + (m.cellW - m.icon) / 2, y + (docked ? 0 : m.iconTop),
                    x + (m.cellW + m.icon) / 2, y + (docked ? 0 : m.iconTop) + m.icon);
        }
        return new Rect(x, y, x + w * m.cellW, y + h * m.cellH);
    }

    /** The item being dragged is hidden where it was, so it looks picked up. */
    void lift(JSONObject o) {
        View before = lifted == null ? null : viewOf(lifted);
        if (before != null) before.setVisibility(VISIBLE);
        lifted = o;
        View v = o == null ? null : viewOf(o);
        if (v != null) v.setVisibility(INVISIBLE);
    }

    // ------------------------------------------------------------------ drag feedback

    void hint(RectF target, int mode) { hint.target(target, mode); }

    /** The outline of where a dragged item would land. */
    private final class Hint extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private RectF target;
        private int mode;

        Hint() {
            super(a);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Math.max(1.5f, m.px(2)));
        }

        void target(RectF r, int mode) {
            target = r;
            this.mode = mode;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            if (target == null || mode == NONE) return;
            float r = m.px(24);
            fill.setColor(mode == JOIN ? Ui.alpha(Ui.accent, .26f) : mode == FREE ? Ui.alpha(Ui.accent, .13f) : Ui.alpha(Ui.DANGER, .10f));
            line.setColor(mode == BAD ? Ui.alpha(Ui.DANGER, .55f) : Ui.alpha(Ui.accent, .85f));
            c.drawRoundRect(target, r, r, fill);
            c.drawRoundRect(target, r, r, line);
        }
    }
}
