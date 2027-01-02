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
 * and apps from an open folder. The moment something is picked up the Remove button comes down and, for an
 * app, its menu opens beside it. Moving the finger carries the thing off and the menu goes away; letting go
 * without moving leaves the menu there (or, for a widget, shows the frame to resize it).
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
    private boolean active, moved, haveOrigin, menuUp, placed;
    private int source, w, h, flip;
    private JSONObject item, folder, landed;
    /** The view that was held, so its menu can open beside it. */
    private View held;
    private String key;
    private float originX, originY;
    /** What the last drag event was over, so a tick comes when it changes. */
    private int lastKind;
    private float lastLeft, lastTop;
    /** From the finger to the middle of the picture that is carried, and where that middle was when it was let go. */
    private float offX, offY, dropX, dropY;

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
        if (v instanceof Tile) {
            carry((Tile) v);
        } else {
            Bitmap picture = snapshot(v);
            float[] at = finger(v);
            start(v, picture, picture.getWidth(), picture.getHeight(), at[0], at[1]);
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
        carry(tile);
    }

    /** Picks up an app from an open folder. */
    void lift(JSONObject from, Icons.App app, Tile tile) {
        if (active) return;
        source = FOLDER;
        item = null;
        folder = from;
        key = app.key;
        w = h = 1;
        carry(tile);
    }

    /**
     * An icon is picked up a little bigger, right where it was and growing out of its own middle, with the
     * finger keeping the same place on it: it does not jump to the finger.
     */
    private void carry(Tile tile) {
        int size = Math.round(m.icon * 1.1f);
        RectF box = tile.iconBox();
        float[] at = finger(tile);
        float grow = (size - box.width()) / 2f;
        start(tile, tile.lift(), size, size, at[0] - box.left + grow, at[1] - box.top + grow);
    }

    /** Where the finger is, in the coordinates of a view. */
    private float[] finger(View v) {
        int[] at = new int[2], base = new int[2];
        v.getLocationOnScreen(at);
        a.root.getLocationOnScreen(base);
        return new float[]{a.root.touchX() - (at[0] - base[0]), a.root.touchY() - (at[1] - base[1])};
    }

    /**
     * @param tx where the finger is on the picture that is carried, in its pixels
     */
    private void start(View view, Bitmap picture, int pw, int ph, float tx, float ty) {
        held = view;
        moved = false;
        // Movement is measured from where the finger was at the hold, not from the first drag event: on a slow
        // phone (or after a quick flick) that event can already be far away, and the drag would count as not moved.
        originX = a.root.touchX();
        originY = a.root.touchY();
        haveOrigin = true;
        menuUp = false;
        placed = false;
        flip = 0;
        offX = pw / 2f - tx;
        offY = ph / 2f - ty;
        View.DragShadowBuilder shadow = new View.DragShadowBuilder(view) {
            @Override public void onProvideShadowMetrics(Point size, Point touch) {
                size.set(pw, ph);
                touch.set(Math.round(tx), Math.round(ty));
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
            menu(true);
            item = null;
            folder = null;
            key = null;
            held = null;
            return;
        }
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        if (source == HOME) a.home.lift(item);
        a.home.edit(false);
        // The Remove button comes down at once, and an app's menu opens beside it while the finger is still down.
        if (source != DRAWER) a.bin.show(true, false);
        menuUp = menu(false);
        Log.i(TAG, "picked up" + (menuUp ? ", menu open beside it" : ""));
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
                a.bin.show(source != DRAWER, false);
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
            a.menus.carry(); // the card that opened at the hold goes: the thing is in the hand now
            if (source == DRAWER) a.closeDrawer(true);
            if (source == FOLDER) a.menus.closeFolder(true);
        }
        if (!moved) return;
        Target t = target(x, y);
        float left = t.rect == null ? -1 : t.rect.left, top = t.rect == null ? -1 : t.rect.top;
        if (t.kind != Home.NONE && t.kind != BAD && (t.kind != lastKind || left != lastLeft || top != lastTop)) Ui.tick(a.root); // a new place to land
        lastKind = t.kind;
        lastLeft = left;
        lastTop = top;
        a.bin.show(source != DRAWER, t.kind == REMOVE);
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

    /**
     * Where a drop with the finger at (x, y) would land, and what would happen there. The place is that of the
     * middle of the picture being carried, which is not always where the finger is.
     */
    private Target target(float x, float y) {
        Target t = new Target();
        float mx = x + offX, my = y + offY;
        if (source != DRAWER && (a.bin.hit(x, y) || a.bin.hit(mx, my))) {
            t.kind = REMOVE;
            return t;
        }
        boolean single = w == 1 && h == 1;
        int cx, cy, page;
        if (single && my > m.dotsY) {
            page = Metrics.DOCK;
            cy = 0;
            cx = clamp((int) Math.floor((mx - m.left) / (float) m.cellW), 0, Metrics.COLS - 1);
        } else {
            page = a.home.page();
            if (single) {
                // the cell whose icon is nearest to the middle of the carried one
                cx = (int) Math.floor((mx - m.left) / (float) m.cellW);
                cy = Math.round((my - m.top - m.iconTop - m.icon / 2f) / (float) m.cellH);
            } else {
                cx = Math.round((mx - w * m.cellW / 2f - m.left) / m.cellW);
                cy = Math.round((my - h * m.cellH / 2f - m.top) / m.cellH);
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
        dropX = x + offX;
        dropY = y + offY;
        Target t = target(x, y);
        if (t.kind != Home.NONE && t.kind != BAD) Ui.confirm(a.root);
        if (t.kind == REMOVE) remove();
        else if (t.kind == FREE) place(t);
        else if (t.kind == JOIN) join(t);
    }

    /**
     * Opens the card for what is held: an app or folder gets its menu, a widget, the clock and the search bar
     * have none. Returns whether a card was opened.
     *
     * @param lit whether to show the held thing lit beside the card, which is for when the finger is already up
     */
    private boolean menu(boolean lit) {
        if (!a.root.hasWindowFocus()) return false;
        if (source == HOME) return a.itemMenu(item, lit);
        if (source == DRAWER) return a.appMenu(key, held, lit);
        return a.folderAppMenu(folder, key, held, lit);
    }

    private void place(Target t) {
        Store s = a.store;
        placed = true;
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
        a.bin.show(false, false);
        a.home.lift(null);
        // Nothing changed when the item was only held, so its view stays.
        if (moved) a.home.rebuild();
        if (landed != null) {
            if (placed) a.home.settle(landed, dropX, dropY);
            else a.home.pop(landed);
        }
        landed = null;
        Log.i(TAG, "drag ended" + (moved ? "" : menuUp ? ", the menu stays" : ""));
        if (!moved && a.root.hasWindowFocus()) {
            if (menuUp) a.menus.lit(); // the finger is up: the held app is shown lit beside its menu
            else if (source == HOME && Store.is(item, "widget")) a.menus.resizer(item);
            else if (source == HOME && !Store.is(item, "clock") && !Store.is(item, "search")) menu(true);
        }
        item = null;
        folder = null;
        key = null;
        held = null;
        menuUp = false;
        placed = false;
    }
}
