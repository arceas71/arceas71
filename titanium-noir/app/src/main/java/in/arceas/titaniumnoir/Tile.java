package in.arceas.titaniumnoir;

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
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint words = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private Icons.App app;
    private List<Icons.App> folder;
    private String label;
    private float size, top, gap;

    Tile(Context c) {
        super(c);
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
        this.app = app;
        this.folder = folder;
        this.label = text > 0 ? label : null;
        this.size = size;
        this.top = top;
        this.gap = gap;
        words.setTextSize(text);
        words.setShadowLayer(Math.max(2, text * .22f), 0, text * .06f, 0xCC000000);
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

    @Override protected void onDraw(Canvas c) {
        float x = (getWidth() - size) / 2;
        boolean down = isPressed();
        if (down) {
            c.save();
            c.scale(.92f, .92f, getWidth() / 2f, top + size / 2);
        }
        box.set(x, top, x + size, top + size);
        body(c);
        if (label != null) {
            CharSequence shown = TextUtils.ellipsize(label, words, getWidth() - size * .05f, TextUtils.TruncateAt.END);
            c.drawText(shown, 0, shown.length(), getWidth() / 2f, top + size + gap, words);
        }
        if (down) c.restore();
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
        paint.setColor(0x4D8B9BAF);
        c.drawRoundRect(box, r, r, paint);
        paint.setColor(0x40D2DEED);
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

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }
}
