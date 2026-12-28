package in.arceas.titaniumnoir;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

/**
 * Sits over everything and lets swipes follow the finger. Taps, long presses and scrolling lists
 * are left to the views below unless the listener claims the swipe.
 */
final class Pager extends FrameLayout {
    interface Listener {
        /** A drag that began at (x, y) and set off along one axis. Return true to take it over. */
        boolean claim(float x, float y, boolean sideways, int direction);

        /** How far the finger has gone since the swipe was taken over (the first bit, the touch slop, is not counted). */
        void drag(float dx, float dy);

        void release(float dx, float dy, float vx, float vy);

        /** A long press on empty space, where no view wanted the touch. */
        void hold(float x, float y);

        /** A short tap on empty space. */
        void tap(float x, float y);
    }

    private final Listener listener;
    private final int slop;
    private final Runnable press = new Runnable() {
        @Override public void run() {
            if (!decided) {
                held = true;
                listener.hold(x0, y0);
            }
        }
    };
    private VelocityTracker speed;
    private float x0, y0, lastX, lastY;
    /** How much of the finger's first movement is left out, so a swipe starts from rest instead of jumping by the slop. */
    private float skipX, skipY;
    private boolean decided, claimed, held;

    Pager(Context c, Listener listener) {
        super(c);
        this.listener = listener;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
    }

    /** Where the finger last was, in this view's own coordinates. */
    float touchX() { return lastX; }

    float touchY() { return lastY; }

    private void follow(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            lastX = e.getX();
            lastY = e.getY();
        }
        if (action == MotionEvent.ACTION_DOWN) {
            x0 = e.getX();
            y0 = e.getY();
            decided = claimed = held = false;
            skipX = skipY = 0;
            if (speed != null) speed.recycle();
            speed = VelocityTracker.obtain();
        }
        if (speed != null) speed.addMovement(e);
        if (!decided && action == MotionEvent.ACTION_MOVE) {
            float dx = e.getX() - x0, dy = e.getY() - y0;
            if (Math.max(Math.abs(dx), Math.abs(dy)) > slop) {
                removeCallbacks(press);
                boolean sideways = Math.abs(dx) > Math.abs(dy);
                decided = true;
                claimed = listener.claim(x0, y0, sideways, (sideways ? dx : dy) > 0 ? 1 : -1);
                if (sideways) skipX = dx > 0 ? slop : -slop;
                else skipY = dy > 0 ? slop : -slop;
            }
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) removeCallbacks(press);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        follow(e);
        return claimed;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        follow(e);
        if (action == MotionEvent.ACTION_DOWN) postDelayed(press, ViewConfiguration.getLongPressTimeout());
        if (!claimed) {
            if (action == MotionEvent.ACTION_UP && !decided && !held) listener.tap(e.getX(), e.getY());
            return true;
        }
        float dx = e.getX() - x0 - skipX, dy = e.getY() - y0 - skipY;
        if (action == MotionEvent.ACTION_MOVE) {
            listener.drag(dx, dy);
        } else if (action == MotionEvent.ACTION_UP) {
            speed.computeCurrentVelocity(1000);
            claimed = false;
            listener.release(dx, dy, speed.getXVelocity(), speed.getYVelocity());
        } else if (action == MotionEvent.ACTION_CANCEL) {
            claimed = false;
            listener.release(0, 0, 0, 0);
        }
        return true;
    }
}
