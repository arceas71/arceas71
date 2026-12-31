package in.arceas.titaniumnoir;

import android.animation.ValueAnimator;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import org.json.JSONObject;

/**
 * The frame that appears round a widget after it is held and let go: drag a dot on one of its edges to make
 * the widget wider, narrower, taller or shorter, a whole cell at a time. Tapping anywhere else puts it away.
 */
final class Resizer extends View {
    private static final int NONE = 0, LEFT = 1, RIGHT = 2, TOP = 3, BOTTOM = 4;

    private final MainActivity a;
    private final Metrics m;
    private final JSONObject item;
    private final Runnable closed;
    private final boolean wide, tall;
    private final int minCols, minRows, slop;
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
            dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Where the outline is drawn: it glides to the cell rectangle after every change. */
    private final RectF shown = new RectF(), from = new RectF(), to = new RectF();
    private ValueAnimator glide, arrive;
    private float grown;
    private int drag = NONE, x, y, w, h;
    private float downX, downY;
    private boolean gone, changed;

    Resizer(Context c, MainActivity a, Metrics m, JSONObject item, AppWidgetProviderInfo info, Runnable closed) {
        super(c);
        this.a = a;
        this.m = m;
        this.item = item;
        this.closed = closed;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        int mode = info == null ? 3 : info.resizeMode;
        wide = (mode & AppWidgetProviderInfo.RESIZE_HORIZONTAL) != 0;
        tall = (mode & AppWidgetProviderInfo.RESIZE_VERTICAL) != 0;
        minCols = info != null && info.minResizeWidth > 0 ? Pick.cells(info.minResizeWidth, m.cellW, m.pad, Metrics.COLS) : 1;
        minRows = info != null && info.minResizeHeight > 0 ? Pick.cells(info.minResizeHeight, m.cellH, m.pad, Metrics.ROWS) : 1;
        x = item.optInt("x");
        y = item.optInt("y");
        w = Math.max(1, item.optInt("w"));
        h = Math.max(1, item.optInt("h"));
        shown.set(cell(x, y, w, h));
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeWidth(Math.max(4, m.px(7)));
        glow.setColor(Ui.alpha(Ui.accent, .22f));
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(Math.max(2, m.px(2.5f)));
        line.setColor(Ui.accent);
        setClickable(true);
    }

    boolean resizable() { return wide || tall; }

    private RectF cell(int x, int y, int w, int h) {
        return new RectF(m.cellLeft(x) + m.pad, m.cellTop(y) + m.pad, m.cellLeft(x) + w * m.cellW - m.pad, m.cellTop(y) + h * m.cellH - m.pad);
    }

    // ------------------------------------------------------------------ coming and going

    void show(ViewGroup parent) {
        android.util.Log.i("TitaniumNoir", "resize frame opens: wider and narrower " + wide + ", taller and shorter " + tall);
        parent.addView(this, new ViewGroup.LayoutParams(-1, -1));
        Interpolator spring = Motion.spring(.62f);
        arrive = ValueAnimator.ofFloat(0f, 1f);
        arrive.setDuration(360);
        arrive.addUpdateListener(v -> {
            grown = spring.getInterpolation(v.getAnimatedFraction());
            invalidate();
        });
        arrive.start();
    }

    void dismiss() {
        if (gone) return;
        gone = true;
        if (closed != null) closed.run();
        if (glide != null) glide.cancel();
        if (arrive != null) arrive.cancel();
        animate().alpha(0f).setDuration(140).withEndAction(() -> {
            ViewGroup p = (ViewGroup) getParent();
            if (p != null) p.removeView(this);
        }).start();
    }

    // ------------------------------------------------------------------ touch

    private float[] handle(int which) {
        switch (which) {
            case LEFT: return new float[]{shown.left, shown.centerY()};
            case RIGHT: return new float[]{shown.right, shown.centerY()};
            case TOP: return new float[]{shown.centerX(), shown.top};
            default: return new float[]{shown.centerX(), shown.bottom};
        }
    }

    private boolean enabled(int which) { return which == LEFT || which == RIGHT ? wide : tall; }

    /** The dot under the finger, if any. */
    private int grab(float fx, float fy) {
        int best = NONE;
        float near = m.px(54);
        for (int which = LEFT; which <= BOTTOM; which++) {
            if (!enabled(which)) continue;
            float[] p = handle(which);
            float d = (float) Math.hypot(fx - p[0], fy - p[1]);
            if (d < near) {
                near = d;
                best = which;
            }
        }
        return best;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float fx = e.getX(), fy = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = fx;
                downY = fy;
                drag = grab(fx, fy);
                if (drag != NONE) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (drag != NONE) move(fx, fy);
                return true;
            case MotionEvent.ACTION_UP:
                if (drag != NONE) {
                    if (changed) {
                        a.store.save();
                        changed = false;
                    }
                } else if (Math.hypot(fx - downX, fy - downY) < slop) {
                    dismiss();
                }
                drag = NONE;
                return true;
            case MotionEvent.ACTION_CANCEL:
                drag = NONE;
                return true;
            default:
                return true;
        }
    }

    /** The edge being dragged goes to the grid line nearest the finger, if there is room for the widget there. */
    private void move(float fx, float fy) {
        int nx = x, ny = y, nw = w, nh = h;
        switch (drag) {
            case RIGHT:
                nw = Pick.snap(fx, m.left, m.cellW, x + minCols, Metrics.COLS) - x;
                break;
            case LEFT:
                nx = Pick.snap(fx, m.left, m.cellW, 0, x + w - minCols);
                nw = x + w - nx;
                break;
            case BOTTOM:
                nh = Pick.snap(fy, m.top, m.cellH, y + minRows, Metrics.ROWS) - y;
                break;
            default:
                ny = Pick.snap(fy, m.top, m.cellH, 0, y + h - minRows);
                nh = y + h - ny;
                break;
        }
        if ((nx == x && ny == y && nw == w && nh == h) || !a.store.free(item.optInt("p"), nx, ny, nw, nh, item)) return;
        x = nx;
        y = ny;
        w = nw;
        h = nh;
        changed = true;
        Store.set(item, "x", x);
        Store.set(item, "y", y);
        Store.set(item, "w", w);
        Store.set(item, "h", h);
        a.home.reshape(item);
        android.util.Log.i("TitaniumNoir", "widget resized to " + w + " by " + h + " at " + x + "," + y);
        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        glideTo(cell(x, y, w, h));
    }

    private void glideTo(RectF target) {
        if (glide != null) glide.cancel();
        from.set(shown);
        to.set(target);
        glide = ValueAnimator.ofFloat(0f, 1f);
        glide.setDuration(170);
        glide.setInterpolator(Motion.OUT);
        glide.addUpdateListener(v -> {
            float k = v.getAnimatedFraction();
            shown.set(from.left + (to.left - from.left) * k, from.top + (to.top - from.top) * k,
                    from.right + (to.right - from.right) * k, from.bottom + (to.bottom - from.bottom) * k);
            invalidate();
        });
        glide.start();
    }

    @Override protected void onDraw(Canvas c) {
        float r = m.px(24);
        c.drawRoundRect(shown, r, r, glow);
        c.drawRoundRect(shown, r, r, line);
        if (grown <= 0f) return;
        float radius = m.px(12) * grown;
        for (int which = LEFT; which <= BOTTOM; which++) {
            if (!enabled(which)) continue;
            float[] p = handle(which);
            dot.setStyle(Paint.Style.FILL);
            dot.setColor(0xFFFFFFFF);
            c.drawCircle(p[0], p[1], radius, dot);
            dot.setStyle(Paint.Style.STROKE);
            dot.setStrokeWidth(Math.max(2, m.px(2.5f)));
            dot.setColor(Ui.accent);
            c.drawCircle(p[0], p[1], radius, dot);
        }
    }
}
