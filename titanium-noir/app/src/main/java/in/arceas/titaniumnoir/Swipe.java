package in.arceas.titaniumnoir;

import android.content.Context;
import android.view.*;
import android.widget.FrameLayout;

/** Claims clear swipes from its children; taps, long presses and scrolling lists pass through. */
final class Swipe extends FrameLayout {
    interface Listener { boolean wants(int dx, int dy); void swiped(int dx, int dy); }
    private final Listener listener;
    private final int slop;
    private float x, y;
    private int dx, dy;

    Swipe(Context c, Listener l) {
        super(c);
        listener = l;
        slop = ViewConfiguration.get(c).getScaledTouchSlop() * 3;
    }

    private boolean track(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { x = e.getX(); y = e.getY(); dx = dy = 0; return false; }
        if (dx != 0 || dy != 0 || e.getActionMasked() != MotionEvent.ACTION_MOVE) return dx != 0 || dy != 0;
        float mx = e.getX() - x, my = e.getY() - y;
        if (Math.max(Math.abs(mx), Math.abs(my)) < slop) return false;
        int sx = Math.abs(mx) > Math.abs(my) ? (mx > 0 ? 1 : -1) : 0, sy = sx == 0 ? (my > 0 ? 1 : -1) : 0;
        if (!listener.wants(sx, sy)) return false;
        dx = sx; dy = sy;
        return true;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) { return track(e); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        track(e);
        if (e.getActionMasked() == MotionEvent.ACTION_UP && (dx != 0 || dy != 0)) listener.swiped(dx, dy);
        return true;
    }
}
