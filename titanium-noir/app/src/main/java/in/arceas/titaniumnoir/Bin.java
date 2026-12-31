package in.arceas.titaniumnoir;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * The Remove button at the top of the screen. It comes down the moment something is picked up, not when
 * it starts to move, and lights up while the thing being carried is over it.
 */
final class Bin extends View {
    private final Metrics m;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
            words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private boolean on;
    /** How far the button has come down (0 hidden, 1 in place) and how lit it is (0 resting, 1 under the finger). */
    private float shown, lit, glowGoal;
    private ValueAnimator coming, glowing;

    Bin(Context c, Metrics m) {
        super(c);
        this.m = m;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(Math.max(1.5f, m.px(2)));
        line.setStrokeCap(Paint.Cap.ROUND);
        words.setTextSize(m.px(21));
        words.setTextAlign(Paint.Align.CENTER);
        words.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    }

    /** Where the button is when it is in place, in screen coordinates. */
    Rect area() {
        int w = m.px(270), h = m.px(68), top = Math.max(m.statusBar + m.px(14), m.px(40));
        return new Rect((m.w - w) / 2, top, (m.w + w) / 2, top + h);
    }

    /** The height of the strip this view needs at the top of the screen. */
    int strip() { return area().bottom + m.px(24); }

    boolean hit(float x, float y) { return on && area().contains((int) x, (int) y); }

    boolean showing() { return on; }

    void show(boolean show, boolean hot) {
        if (show != on) {
            on = show;
            if (coming != null) coming.cancel();
            coming = ValueAnimator.ofFloat(shown, show ? 1f : 0f);
            coming.setDuration(show ? 320 : 170);
            coming.setInterpolator(show ? Motion.spring(.72f) : Motion.IN);
            coming.addUpdateListener(v -> {
                shown = (Float) v.getAnimatedValue();
                invalidate();
            });
            coming.start();
        }
        float goal = show && hot ? 1f : 0f;
        if (goal != glowGoal) {
            glowGoal = goal;
            if (glowing != null) glowing.cancel();
            glowing = ValueAnimator.ofFloat(lit, goal);
            glowing.setDuration(140);
            glowing.addUpdateListener(v -> {
                lit = (Float) v.getAnimatedValue();
                invalidate();
            });
            glowing.start();
        }
    }

    private static int mix(int a, int b, float k) {
        int out = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int x = (a >>> shift) & 255, y = (b >>> shift) & 255;
            out |= Math.round(x + (y - x) * k) << shift;
        }
        return out;
    }

    private static int fade(int colour, float k) {
        return Math.round((colour >>> 24) * Math.max(0f, Math.min(1f, k))) << 24 | (colour & 0xFFFFFF);
    }

    @Override protected void onDraw(Canvas c) {
        if (shown <= .01f) return;
        Rect z = area();
        float r = z.height() / 2f, k = Math.min(1f, shown * 1.8f), grow = 1f + .05f * lit;
        c.save();
        c.translate(0, -(1 - shown) * (z.bottom + m.px(10)));
        c.scale(grow, grow, z.centerX(), z.centerY());
        box.set(z);
        fill.setColor(fade(mix(Ui.alpha(Ui.glassMid, .94f), Ui.alpha(mix(Ui.glassMid, Ui.DANGER, .5f), .97f), lit), k));
        c.drawRoundRect(box, r, r, fill);
        float stroke = line.getStrokeWidth();
        if (lit > .01f) { // a soft red glow round the button while something is over it
            line.setStrokeWidth(stroke * 5);
            line.setColor(fade(Ui.alpha(Ui.DANGER, .22f * lit), k));
            c.drawRoundRect(box, r, r, line);
            line.setStrokeWidth(stroke);
        }
        line.setColor(fade(mix(Ui.alpha(Ui.accent, .6f), Ui.DANGER, lit), k));
        c.drawRoundRect(box, r, r, line);
        float cx = z.left + m.px(58), cy = z.centerY(), s = m.px(9);
        line.setColor(fade(mix(Ui.accent, 0xFFFFFFFF, lit), k));
        c.drawLine(cx - s, cy - s, cx + s, cy + s, line);
        c.drawLine(cx - s, cy + s, cx + s, cy - s, line);
        words.setColor(fade(0xFFFFFFFF, k));
        c.drawText("Remove", z.centerX() + m.px(22), cy + m.px(7), words);
        c.restore();
    }

    @Override protected void onDetachedFromWindow() {
        if (coming != null) coming.cancel();
        if (glowing != null) glowing.cancel();
        super.onDetachedFromWindow();
    }
}
