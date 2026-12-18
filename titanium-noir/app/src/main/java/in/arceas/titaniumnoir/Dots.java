package in.arceas.titaniumnoir;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** The row of page dots. The lit dot slides along with the page. */
final class Dots extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dot, pitch;
    private final int count;
    private float position;

    Dots(Context c, Metrics m, int count) {
        super(c);
        this.count = count;
        dot = m.px(10);
        pitch = m.px(20);
    }

    void position(float p) {
        position = p;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float x = (getWidth() - ((count - 1) * pitch + dot)) / 2 + dot / 2, y = getHeight() / 2f;
        for (int i = 0; i < count; i++) {
            float lit = Math.max(0f, 1f - Math.abs(i - position));
            paint.setColor((Math.round(0x66 + 0x99 * lit) << 24) | 0xFFFFFF);
            c.drawCircle(x + i * pitch, y, dot / 2, paint);
        }
    }
}
