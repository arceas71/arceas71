package in.arceas.titaniumnoir;

import android.content.ClipData;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.DragEvent;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewConfiguration;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Picking things up and putting them down: items already on the home screen, apps from the drawer
 * and apps from an open folder. Letting go without moving opens the item's menu instead.
 */
final class Dnd {
    static final int HOME = 0, DRAWER = 1, FOLDER = 2;
    private static final int FREE = 1, JOIN = 2, BAD = 3, REMOVE = 4;
    private static final String TAG = "TitaniumNoir";

    private final class Target {
        int kind, page, x, y;
        JSONObject over;
        RectF rect;
    }

    private final MainActivity a;
    private final Metrics m;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final int slop;
    private boolean active, moved, haveOrigin;
    private int source, w, h, flip;
    private JSONObject item, folder, landed;
    /** The view that was held, so its menu can open beside it. */
    private View held;
    private String key;
    private float originX, originY;

    private final Runnable flipper = new Runnable() {
        @Override public void run() {
            int next = a.home.page() + flip;
            if (flip == 0 || next < 0 || next >= Metrics.PAGES) return;
            a.home.goTo(next, true);
            a.root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            handler.postDelayed(this, 900);
        }
    };

    Dnd(MainActivity a, Metrics m) {
        this.a = a;
        this.m = m;
        slop = ViewConfiguration.get(a).getScaledTouchSlop() * 2;
    }

    boolean active() { return active; }

    // ------------------------------------------------------------------ picking up

    /** Picks up something that is on the home screen. */
    void lift(JSONObject o, View v) {
        if (active) return;
        source = HOME;
        item = o;
        folder = null;
        key = null;
        w = Math.max(1, o.optInt("w"));
        h = Math.max(1, o.optInt("h"));
        Bitmap picture;
        if (v instanceof Tile) {
            picture = ((Tile) v).lift();
            start(v, picture, Math.round(m.icon * 1.1f), Math.round(m.icon * 1.1f));
        } else {
            picture = snapshot(v);
            start(v, picture, picture.getWidth(), picture.getHeight());
        }
    }

    /** Picks up an app from the drawer. */
    void lift(Icons.App app, Tile tile) {
        if (active) return;
        source = DRAWER;
        item = null;
        folder = null;
        key = app.key;
        w = h = 1;
        start(tile, tile.lift(), Math.round(m.icon * 1.1f), Math.round(m.icon * 1.1f));
    }

    /** Picks up an app from an open folder. */
    void lift(JSONObject from, Icons.App app, Tile tile) {
        if (active) return;
        source = FOLDER;
        item = null;
        folder = from;
        key = app.key;
        w = h = 1;
        start(tile, tile.lift(), Math.round(m.icon * 1.1f), Math.round(m.icon * 1.1f));
    }

    private void start(View view, Bitmap picture, int pw, int ph) {
        held = view;
        moved = false;
        haveOrigin = false;
        flip = 0;
        View.DragShadowBuilder shadow = new View.DragShadowBuilder(view) {
            @Override public void onProvideShadowMetrics(Point size, Point touch) {
                size.set(pw, ph);
                touch.set(pw / 2, ph / 2);
            }

            @Override public void onDrawShadow(Canvas c) {
                c.drawBitmap(picture, null, new Rect(0, 0, pw, ph), paint);
            }
        };
        active = true;
        Log.i(TAG, "lift from " + (source == HOME ? "home" : source == DRAWER ? "drawer" : "folder"));
        ClipData clip = ClipData.newPlainText("titanium-noir", key != null ? key : "item");
        if (!view.startDragAndDrop(clip, shadow, null, View.DRAG_FLAG_OPAQUE)) {
            // The system could not pick it up, most likely because the finger is already off the glass.
            // A long press that has run its course should still open the menu, not do nothing.
            active = false;
            Log.i(TAG, "drag could not start, opening the menu");
            if (a.root.hasWindowFocus()) menu();
            item = null;
            folder = null;
            key = null;
            held = null;
            return;
        }
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        // The Remove button waits until the finger really moves (see over): a hold that only wants the menu never shows it.
        if (source == HOME) a.home.lift(item);
    }

    private static Bitmap snapshot(View v) {
        Bitmap b = Bitmap.createBitmap(Math.max(1, v.getWidth()), Math.max(1, v.getHeight()), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        return b;
    }

    // ------------------------------------------------------------------ while dragging

    boolean onDrag(View v, DragEvent e) {
        switch (e.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
                return active;
            case DragEvent.ACTION_DRAG_ENTERED:
                // The system gives no position here (it is always 0, 0); the location events that follow do.
                return true;
            case DragEvent.ACTION_DRAG_LOCATION:
                over(e.getX(), e.getY());
                return true;
            case DragEvent.ACTION_DRAG_EXITED:
                a.home.hint(null, Home.NONE);
                a.home.zone(source != DRAWER, false);
                stopFlip();
                return true;
            case DragEvent.ACTION_DROP:
                drop(e.getX(), e.getY());
                return true;
            case DragEvent.ACTION_DRAG_ENDED:
                end();
                return true;
            default:
                return false;
        }
    }

    private void over(float x, float y) {
        if (!active) return;
        if (!haveOrigin) {
            haveOrigin = true;
            originX = x;
            originY = y;
            Log.i(TAG, "drag begins at " + Math.round(x) + "," + Math.round(y));
        }
        if (!moved && Math.hypot(x - originX, y - originY) > slop) {
            moved = true;
            Log.i(TAG, "drag moved");
            if (source == DRAWER) a.closeDrawer(true);
        }
        if (!moved) return;
        Target t = target(x, y);
        a.home.zone(source != DRAWER, t.kind == REMOVE);
        a.home.hint(t.rect, t.kind == FREE ? Home.FREE : t.kind == JOIN ? Home.JOIN : t.kind == BAD ? Home.BAD : Home.NONE);
        int dir = x < m.px(34) ? -1 : x > m.w - m.px(34) ? 1 : 0;
        if (dir != flip) {
            stopFlip();
            flip = dir;
            if (dir != 0) handler.postDelayed(flipper, 600);
        }
    }

    private void stopFlip() {
        handler.removeCallbacks(flipper);
        flip = 0;
    }

    /** Where a drop at this point would land, and what would happen there. */
    private Target target(float x, float y) {
        Target t = new Target();
        if (source != DRAWER && a.home.inZone(x, y)) {
            t.kind = REMOVE;
            return t;
        }
        boolean single = w == 1 && h == 1;
        int cx, cy, page;
        if (single && y > m.dotsY) {
            page = Metrics.DOCK;
            cy = 0;
            cx = clamp((int) Math.floor((x - m.left) / (float) m.cellW), 0, Metrics.COLS - 1);
        } else {
            page = a.home.page();
            if (single) {
                cx = (int) Math.floor((x - m.left) / (float) m.cellW);
                cy = (int) Math.floor((y - m.top) / (float) m.cellH);
            } else {
                cx = Math.round((x - w * m.cellW / 2f - m.left) / m.cellW);
                cy = Math.round((y - h * m.cellH / 2f - m.top) / m.cellH);
            }
            cx = clamp(cx, 0, Metrics.COLS - w);
            cy = clamp(cy, 0, Metrics.ROWS - h);
        }
        t.page = page;
        t.x = cx;
        t.y = cy;
        t.over = a.store.at(page, cx, cy, item);
        String moving = key != null ? key : item.optString("key");
        boolean app = item == null || Store.is(item, "app");
        boolean overApp = Store.is(t.over, "app") && !t.over.optString("key").equals(moving);
        if (single && app && t.over != null && t.over != folder && (overApp || Store.is(t.over, "folder"))) t.kind = JOIN;
        else if (a.store.free(page, cx, cy, w, h, item)) t.kind = FREE;
        else t.kind = BAD;
        t.rect = outline(page, cx, cy);
        return t;
    }

    private RectF outline(int page, int cx, int cy) {
        if (w == 1 && h == 1) {
            float x = m.cellLeft(cx) + (m.cellW - m.icon) / 2f;
            float y = page == Metrics.DOCK ? m.dockTop : m.cellTop(cy) + m.iconTop;
            return new RectF(x, y, x + m.icon, y + m.icon);
        }
        float x = m.cellLeft(cx) + m.pad, y = m.cellTop(cy) + m.pad;
        return new RectF(x, y, x + w * m.cellW - 2 * m.pad, y + h * m.cellH - 2 * m.pad);
    }

    private static int clamp(int v, int low, int high) { return Math.max(low, Math.min(Math.max(low, high), v)); }

    // ------------------------------------------------------------------ putting down

    private void drop(float x, float y) {
        stopFlip();
        if (!moved && haveOrigin && Math.hypot(x - originX, y - originY) > slop) moved = true;
        Log.i(TAG, "drop at " + Math.round(x) + "," + Math.round(y) + (moved ? " after moving" : " without moving"));
        if (!moved) return;
        Target t = target(x, y);
        if (t.kind == REMOVE) remove();
        else if (t.kind == FREE) place(t);
        else if (t.kind == JOIN) join(t);
    }

    private void menu() {
        if (source == HOME) a.itemMenu(item);
        else if (source == DRAWER) a.appMenu(key, held);
        else a.folderAppMenu(folder, key);
    }

    private void place(Target t) {
        Store s = a.store;
        if (source == HOME) {
            Store.set(item, "p", t.page);
            Store.set(item, "x", t.x);
            Store.set(item, "y", t.y);
            s.save();
            landed = item;
            return;
        }
        if (source == FOLDER) s.leave(folder, key);
        JSONObject o = Store.item("app", t.page, t.x, t.y, 1, 1);
        Store.set(o, "key", key);
        s.add(o);
        landed = o;
    }

    private void join(Target t) {
        Store s = a.store;
        JSONObject over = t.over;
        String moving = key != null ? key : item.optString("key");
        if (Store.is(over, "app")) {
            JSONArray keys = new JSONArray();
            keys.put(over.optString("key"));
            keys.put(moving);
            Store.set(over, "t", "folder");
            Store.set(over, "name", "Folder");
            Store.set(over, "keys", keys);
            over.remove("key");
        } else {
            JSONArray keys = over.optJSONArray("keys");
            boolean there = false;
            for (int i = 0; i < keys.length(); i++) there |= keys.optString(i).equals(moving);
            if (!there) keys.put(moving);
        }
        if (source == HOME) s.remove(item);
        else if (source == FOLDER) s.leave(folder, moving);
        s.save();
        landed = over;
    }

    private void remove() {
        if (source == HOME) {
            if (Store.is(item, "widget")) a.widgets.forget(item.optInt("id"));
            a.store.remove(item);
        } else if (source == FOLDER) {
            a.store.leave(folder, key);
        }
    }

    private void end() {
        if (!active) return;
        stopFlip();
        active = false;
        a.home.hint(null, Home.NONE);
        a.home.zone(false, false);
        a.home.lift(null);
        // Nothing changed when the item was only held, so its view stays: the menu opens beside it.
        if (moved) a.home.rebuild();
        if (landed != null) a.home.pop(landed);
        landed = null;
        Log.i(TAG, "drag ended" + (moved ? "" : ", opening the menu"));
        if (!moved && a.root.hasWindowFocus()) menu();
        item = null;
        folder = null;
        key = null;
        held = null;
    }
}
