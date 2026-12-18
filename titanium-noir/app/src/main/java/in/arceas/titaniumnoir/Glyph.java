package in.arceas.titaniumnoir;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** A few small line pictures, drawn in code so they stay sharp at any size. */
final class Glyph extends View {
    static final int SEARCH = 0, GEAR = 1, CROSS = 2, PLUS = 3, MINUS = 4;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int kind;

    Glyph(Context c, int kind, int colour) {
        super(c);
        this.kind = kind;
        paint.setColor(colour);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void colour(int colour) {
        paint.setColor(colour);
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float room = Math.min(getWidth() - getPaddingLeft() - getPaddingRight(), getHeight() - getPaddingTop() - getPaddingBottom());
        float s = room, x = getPaddingLeft() + (getWidth() - getPaddingLeft() - getPaddingRight()) / 2f,
                y = getPaddingTop() + (getHeight() - getPaddingTop() - getPaddingBottom()) / 2f;
        paint.setStrokeWidth(s * .09f);
        switch (kind) {
            case SEARCH:
                c.drawCircle(x - s * .06f, y - s * .06f, s * .27f, paint);
                c.drawLine(x + s * .15f, y + s * .15f, x + s * .36f, y + s * .36f, paint);
                break;
            case GEAR:
                c.drawCircle(x, y, s * .26f, paint);
                c.drawCircle(x, y, s * .09f, paint);
                paint.setStrokeWidth(s * .13f);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
                    c.drawLine(x + cos * s * .36f, y + sin * s * .36f, x + cos * s * .44f, y + sin * s * .44f, paint);
                }
                break;
            case CROSS:
                c.drawLine(x - s * .24f, y - s * .24f, x + s * .24f, y + s * .24f, paint);
                c.drawLine(x - s * .24f, y + s * .24f, x + s * .24f, y - s * .24f, paint);
                break;
            case PLUS:
                c.drawLine(x - s * .26f, y, x + s * .26f, y, paint);
                c.drawLine(x, y - s * .26f, x, y + s * .26f, paint);
                break;
            default:
                c.drawLine(x - s * .26f, y, x + s * .26f, y, paint);
        }
    }
}
