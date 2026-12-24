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
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** The home screen: three pages that slide, the bottom row, the page dots and what you drag onto them. */
final class Home extends FrameLayout {
    static final int NONE = 0, FREE = 1, JOIN = 2, BAD = 3;

    private final MainActivity a;
    private final Metrics m;
    private final FrameLayout strip, dock;
    private final FrameLayout[] pages = new FrameLayout[Metrics.PAGES];
    private final Dots dots;
    private final Hint hint;
    private final Motion.Chase glide;
    private final WallpaperManager wallpapers;
    private float position;
    private JSONObject lifted;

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
        wallpapers = WallpaperManager.getInstance(a);
        strip = new FrameLayout(a);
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
    }

    // ------------------------------------------------------------------ pages

    float position() { return position; }

    int page() { return Math.round(Math.max(0, Math.min(Metrics.PAGES - 1, position))); }

    /** Slides the pages to p. The page that leaves shrinks and fades a little, the one that arrives grows in. */
    void position(float p) {
        position = p;
        strip.setTranslationX(-p * m.w);
        dots.position(Math.max(0, Math.min(Metrics.PAGES - 1, p)));
        for (int i = 0; i < pages.length; i++) {
            float d = Math.min(1f, Math.abs(i - p));
            float k = 1f - .09f * d;
            pages[i].setScaleX(k);
            pages[i].setScaleY(k);
            pages[i].setAlpha(1f - .55f * d);
        }
        slideWallpaper(p);
    }

    /** The wallpaper drifts a little with the pages, as it does on the stock home screen. */
    private void slideWallpaper(float p) {
        IBinder window = getWindowToken();
        if (window == null) return;
        try {
            wallpapers.setWallpaperOffsets(window, Math.max(0f, Math.min(1f, p / (Metrics.PAGES - 1))), .5f);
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
        slideWallpaper(position);
    }

    void goTo(int target, boolean animate) { goTo(target, animate, 0f); }

    /** @param velocity how fast the pages were moving, in pages a second, so a flick carries on into the move */
    void goTo(int target, boolean animate, float velocity) {
        stop();
        target = Math.max(0, Math.min(Metrics.PAGES - 1, target));
        if (!animate || target == position) {
            position(target);
            return;
        }
        if ((target - position) * velocity < 0) velocity = 0; // a speed that disagrees with the move is not trusted
        glide.start(position, target, Math.max(-8f, Math.min(8f, velocity)), 330f, .88f, this::position, null);
    }

    /** Brings any move to a halt and puts everything at rest where it is. */
    void stop() {
        glide.stop();
        for (FrameLayout p : pages) p.animate().cancel();
        dock.animate().cancel();
        dock.setTranslationY(0f);
        dock.setAlpha(1f);
        position(position);
    }

    /** Plays when the home screen comes back after an app: the icons settle in from slightly large. */
    void enter() {
        android.util.Log.i("TitaniumNoir", "welcome back");
        View page = pages[page()];
        page.animate().cancel();
        dock.animate().cancel();
        page.setScaleX(1.06f);
        page.setScaleY(1.06f);
        page.setAlpha(.4f);
        page.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(300).setInterpolator(Motion.OUT).start();
        dock.setTranslationY(m.px(40));
        dock.setAlpha(.4f);
        dock.animate().translationY(0f).alpha(1f).setStartDelay(30).setDuration(320).setInterpolator(Motion.OUT).start();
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
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xCC232B36, 0xCC0B1020});
        g.setCornerRadius(m.px(41));
        g.setStroke(Math.max(1, m.px(1.5f)), 0x664E627B);
        f.setBackground(g);
        Glyph glyph = new Glyph(a, Glyph.SEARCH, 0xFFB8C4D6);
        LayoutParams gp = new LayoutParams(m.px(40), m.px(40), Gravity.CENTER_VERTICAL);
        gp.leftMargin = m.px(26);
        f.addView(glyph, gp);
        TextView t = new TextView(a);
        t.setText("Search");
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px(21));
        t.setTextColor(0xFFB8C4D6);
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

    void zone(boolean show, boolean hot) { hint.zone(show, hot); }

    boolean inZone(float x, float y) { return hint.zone && hint.area().contains((int) x, (int) y); }

    /** The outline of where a dragged item would land, and the Remove button that appears at the top. */
    private final class Hint extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
                words = new Paint(Paint.ANTI_ALIAS_FLAG);
        private RectF target;
        private int mode;
        private boolean zone, hot;
        /** How far the Remove button has come down: 0 hidden, 1 in place. */
        private float shown;
        private ValueAnimator coming;

        Hint() {
            super(a);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Math.max(1.5f, m.px(2)));
            words.setColor(0xFFFFFFFF);
            words.setTextSize(m.px(20));
            words.setTextAlign(Paint.Align.CENTER);
            words.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }

        void target(RectF r, int mode) {
            target = r;
            this.mode = mode;
            invalidate();
        }

        void zone(boolean show, boolean hot) {
            boolean was = zone;
            zone = show;
            this.hot = hot;
            if (show != was) {
                if (coming != null) coming.cancel();
                coming = ValueAnimator.ofFloat(shown, show ? 1f : 0f);
                coming.setDuration(show ? 300 : 170);
                coming.setInterpolator(show ? Motion.spring(.7f) : Motion.IN);
                coming.addUpdateListener(v -> {
                    shown = (Float) v.getAnimatedValue();
                    invalidate();
                });
                coming.start();
            }
            invalidate();
        }

        private int fade(int colour, float k) {
            return Math.round((colour >>> 24) * Math.max(0f, Math.min(1f, k))) << 24 | (colour & 0xFFFFFF);
        }

        Rect area() {
            int w = m.px(270), h = m.px(68), top = Math.max(m.statusBar + m.px(14), m.px(40));
            return new Rect((m.w - w) / 2, top, (m.w + w) / 2, top + h);
        }

        @Override protected void onDraw(Canvas c) {
            if (target != null && mode != NONE) {
                float r = m.px(24);
                fill.setColor(mode == JOIN ? 0x40D2DEED : mode == FREE ? 0x1CD2DEED : 0x10D2DEED);
                line.setColor(mode == BAD ? 0x40D2DEED : 0xA0D2DEED);
                c.drawRoundRect(target, r, r, fill);
                c.drawRoundRect(target, r, r, line);
            }
            if (shown > .01f) {
                Rect z = area();
                float r = z.height() / 2f, fade = shown * 1.8f;
                c.save();
                c.translate(0, -(1 - shown) * (z.bottom + m.px(10)));
                fill.setColor(fade(hot ? 0xF03A4558 : 0xD01B232E, fade));
                line.setColor(fade(hot ? 0xFFD2DEED : 0x884E627B, fade));
                RectF box = new RectF(z);
                c.drawRoundRect(box, r, r, fill);
                c.drawRoundRect(box, r, r, line);
                float cx = z.left + m.px(58), cy = z.centerY(), k = m.px(9);
                line.setColor(fade(0xFFEEF3FA, fade));
                c.drawLine(cx - k, cy - k, cx + k, cy + k, line);
                c.drawLine(cx - k, cy + k, cx + k, cy - k, line);
                words.setAlpha(Math.round(255 * Math.max(0f, Math.min(1f, fade))));
                c.drawText("Remove", z.centerX() + m.px(22), cy + m.px(7), words);
                c.restore();
            }
        }
    }
}
