package in.arceas.titaniumnoir;

import android.appwidget.AppWidgetHostView;
import android.content.Context;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

/** A widget on the home screen. Holding it picks it up, like holding an app. */
final class WidgetBox extends AppWidgetHostView {
    interface Hold { void hold(WidgetBox box); }

    Hold hold;

    private final int slop;
    private final Runnable press = new Runnable() {
        @Override public void run() {
            held = true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            if (hold != null) hold.hold(WidgetBox.this);
        }
    };
    private float x0, y0;
    private boolean held;

    WidgetBox(Context c) {
        super(c);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        float rawX = e.getRawX(), rawY = e.getRawY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                held = false;
                x0 = rawX;
                y0 = rawY;
                postDelayed(press, ViewConfiguration.getLongPressTimeout());
                break;
            case MotionEvent.ACTION_MOVE:
                if (Math.hypot(rawX - x0, rawY - y0) > slop) removeCallbacks(press);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(press);
                break;
            default:
                break;
        }
        return super.dispatchTouchEvent(e);
    }

    /** Once picked up, the widget's own views stop getting the touch. */
    @Override public boolean onInterceptTouchEvent(MotionEvent e) { return held; }

    @Override public boolean onTouchEvent(MotionEvent e) { return true; }
}
