package in.arceas.titaniumnoir;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import java.util.List;

/** An app or a folder: its icon with the name under it. */
final class Tile extends View {
    /** The green of the dot the Realme home screen puts in front of the name of a new app. */
    private static final int NEW = 0xFF34D17A;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint words = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Motion.Chase springy;
    /** How small the tile is while a finger is on it, and where that is headed. */
    private float pressed = 1f, goal = 1f;
    /** An icon that was still being drawn when the tile was made fades and settles in once it is ready. */
    private boolean ready = true;
    private float arrive = 1f;
    private ValueAnimator arriving;
    private Icons.App app;
    private List<Icons.App> folder;
    private String label;
    private float size, top, gap;

    Tile(Context c) {
        super(c);
        springy = new Motion.Chase(c);
        words.setColor(0xFFFFFFFF);
        words.setTextAlign(Paint.Align.CENTER);
        words.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    }

    /**
     * @param size side of the icon, in pixels
     * @param top  gap above the icon
     * @param text height of the name, or 0 to leave it out
     * @param gap  distance from the bottom of the icon to the baseline of the name
     */
    void show(Icons.App app, List<Icons.App> folder, String label, float size, float top, float text, float gap) {
        if (this.app != app) { // a tile handed to another app starts again; the same app drawn later is what arrives
            if (arriving != null) arriving.cancel();
            arrive = 1f;
            ready = app == null || app.icon != null;
        }
        this.app = app;
        this.folder = folder;
        this.label = text > 0 ? label : null;
        this.size = size;
        this.top = top;
        this.gap = gap;
        words.setTextSize(text);
        words.setShadowLayer(Math.max(2, text * .22f), 0, text * .06f, 0xCC000000);
        dot.setColor(NEW);
        dot.setShadowLayer(Math.max(2, text * .22f), 0, text * .06f, 0xCC000000);
        setContentDescription(label);
        invalidate();
    }

    Icons.App app() { return app; }

    List<Icons.App> folder() { return folder; }

    /** The icon alone, for the picture that follows a finger while dragging. */
    Bitmap lift() {
        int s = Math.max(1, Math.round(size));
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        box.set(0, 0, s, s);
        body(c);
        return b;
    }

    /** Where the icon sits, in this view's own coordinates. */
    RectF iconBox() {
        float x = (getWidth() - size) / 2;
        return new RectF(x, top, x + size, top + size);
    }

    /** The whole tile, icon and name, as it looks at rest. */
    Bitmap picture() {
        Bitmap b = Bitmap.createBitmap(Math.max(1, getWidth()), Math.max(1, getHeight()), Bitmap.Config.ARGB_8888);
        paintAll(new Canvas(b), 1f);
        return b;
    }

    @Override protected void onDraw(Canvas c) { paintAll(c, pressed); }

    private void paintAll(Canvas c, float scale) {
        float x = (getWidth() - size) / 2;
        boolean shrunk = scale != 1f;
        if (shrunk) {
            c.save();
            c.scale(scale, scale, getWidth() / 2f, top + size / 2);
        }
        box.set(x, top, x + size, top + size);
        if (!ready && app != null && app.icon != null) arrival();
        if (arrive != 1f && folder == null) {
            float k = .78f + .22f * arrive;
            c.save();
            c.scale(k, k, box.centerX(), box.centerY());
            paint.setAlpha(Math.round(255 * Math.min(1f, arrive * 1.6f)));
            body(c);
            paint.setAlpha(255);
            c.restore();
        } else {
            body(c);
        }
        if (label != null) {
            boolean isNew = app != null && app.fresh;
            float r = words.getTextSize() * .27f, space = isNew ? 2 * r + words.getTextSize() * .4f : 0;
            CharSequence shown = TextUtils.ellipsize(label, words, getWidth() - size * .05f - space, TextUtils.TruncateAt.END);
            float baseline = top + size + gap, middle = getWidth() / 2f + space / 2;
            c.drawText(shown, 0, shown.length(), middle, baseline, words);
            if (isNew) {
                float left = middle - words.measureText(shown, 0, shown.length()) / 2;
                c.drawCircle(left - space + r, baseline - words.getTextSize() * .32f, r, dot);
            }
        }
        if (shrunk) c.restore();
    }

    /** The icon has just been drawn: it grows in from a little smaller, fading up, with a small settle. */
    private void arrival() {
        ready = true;
        if (!isAttachedToWindow() || Motion.speed(getContext()) <= 0f) return;
        arrive = 0f;
        arriving = ValueAnimator.ofFloat(0f, 1f);
        arriving.setDuration(420);
        arriving.setInterpolator(Motion.spring(.7f));
        arriving.addUpdateListener(v -> {
            arrive = (Float) v.getAnimatedValue();
            invalidate();
        });
        arriving.start();
    }

    private void body(Canvas c) {
        if (folder != null) drawFolder(c);
        else drawIcon(c, app == null ? null : app.icon, box);
    }

    private void drawIcon(Canvas c, Bitmap icon, RectF where) {
        if (icon != null) {
            c.drawBitmap(icon, null, where, paint);
            return;
        }
        paint.setColor(0xCC131922); // still being drawn
        c.drawRoundRect(where, where.width() * .22f, where.width() * .22f, paint);
        paint.setColor(0xFFFFFFFF);
    }

    /** A frosted square holding up to nine small icons. */
    private void drawFolder(Canvas c) {
        float s = box.width(), r = s * .22f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x3C8B9BAF);
        c.drawRoundRect(box, r, r, paint);
        paint.setColor(0x30D2DEED);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1, s * .012f));
        c.drawRoundRect(box, r, r, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        float inset = s * .113f, small = s * .21f, step = (s - 2 * inset - small) / 2;
        RectF at = new RectF();
        for (int i = 0; i < Math.min(9, folder.size()); i++) {
            float x = box.left + inset + (i % 3) * step, y = box.top + inset + (i / 3) * step;
            at.set(x, y, x + small, y + small);
            drawIcon(c, folder.get(i).icon, at);
        }
    }

    /** Presses in quickly under a finger and springs back, with a little overshoot, when it lets go. */
    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        boolean down = isPressed();
        float target = down ? .9f : 1f;
        if (target != goal) {
            goal = target;
            springy.start(pressed, target, 0f, down ? 900f : 380f, down ? 1f : .42f, v -> {
                pressed = v;
                invalidate();
            }, null);
        }
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        springy.stop();
        if (arriving != null) arriving.cancel();
        arrive = 1f;
        pressed = goal = 1f;
        super.onDetachedFromWindow();
    }
}
