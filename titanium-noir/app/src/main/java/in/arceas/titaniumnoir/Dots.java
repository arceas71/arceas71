package in.arceas.titaniumnoir;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * The row of page dots. The lit one is a small capsule of the accent colour that stretches toward the next
 * dot while a page turns, and gathers itself up again when it arrives.
 */
final class Dots extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final float dot, pitch;
    private final int count;
    private float position;

    Dots(Context c, Metrics m, int count) {
        super(c);
        this.count = count;
        dot = m.px(11);
        pitch = m.px(26);
    }

    void position(float p) {
        position = p;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float x = (getWidth() - ((count - 1) * pitch + dot)) / 2 + dot / 2, y = getHeight() / 2f, r = dot / 2;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Ui.alpha(0xFFFFFF, .42f));
        for (int i = 0; i < count; i++) c.drawCircle(x + i * pitch, y, r, paint);
        // The head of the capsule leads in the first half of the move, the tail follows in the second.
        float p = Math.max(0f, Math.min(count - 1, position));
        int from = Math.min(count - 2, (int) p);
        float f = count < 2 ? 0 : p - from;
        float head = Math.min(1f, f * 2f), tail = Math.max(0f, f * 2f - 1f);
        head = head * head * (3 - 2 * head);
        tail = tail * tail * (3 - 2 * tail);
        float left = x + (from + tail) * pitch - r, right = x + (from + head) * pitch + r;
        box.set(left, y - r * 1.12f, right, y + r * 1.12f);
        paint.setColor(Ui.accent);
        c.drawRoundRect(box, r * 1.12f, r * 1.12f, paint);
    }
}
