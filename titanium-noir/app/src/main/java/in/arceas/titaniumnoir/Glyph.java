package in.arceas.titaniumnoir;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** A few small line pictures, drawn in code so they stay sharp at any size. */
final class Glyph extends View {
    static final int SEARCH = 0, GEAR = 1, CROSS = 2, PLUS = 3, MINUS = 4,
            INFO = 5, TRASH = 6, REMOVE = 7, ADD = 8, EDIT = 9, RESIZE = 10, WIDGET = 11, OPEN = 12, IMAGE = 13, SUN = 14,
            CHECK = 15, HOME = 16, REFRESH = 17, SWIPE = 18, PALETTE = 19, DROP = 20;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF box = new RectF();
    private final int kind;

    Glyph(Context c, int kind, int colour) {
        super(c);
        this.kind = kind;
        paint.setColor(colour);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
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
            case INFO:
                paint.setStrokeWidth(s * .08f);
                c.drawCircle(x, y, s * .4f, paint);
                c.drawLine(x, y - s * .02f, x, y + s * .17f, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(x, y - s * .17f, s * .05f, paint);
                paint.setStyle(Paint.Style.STROKE);
                break;
            case TRASH:
                paint.setStrokeWidth(s * .08f);
                c.drawLine(x - s * .36f, y - s * .22f, x + s * .36f, y - s * .22f, paint);
                path.reset();
                path.moveTo(x - s * .12f, y - s * .22f);
                path.lineTo(x - s * .12f, y - s * .36f);
                path.lineTo(x + s * .12f, y - s * .36f);
                path.lineTo(x + s * .12f, y - s * .22f);
                c.drawPath(path, paint);
                path.reset();
                path.moveTo(x - s * .25f, y - s * .12f);
                path.lineTo(x - s * .21f, y + s * .37f);
                path.lineTo(x + s * .21f, y + s * .37f);
                path.lineTo(x + s * .25f, y - s * .12f);
                c.drawPath(path, paint);
                c.drawLine(x - s * .08f, y - s * .02f, x - s * .08f, y + s * .24f, paint);
                c.drawLine(x + s * .08f, y - s * .02f, x + s * .08f, y + s * .24f, paint);
                break;
            case REMOVE:
                paint.setStrokeWidth(s * .08f);
                c.drawCircle(x, y, s * .4f, paint);
                c.drawLine(x - s * .17f, y, x + s * .17f, y, paint);
                break;
            case ADD:
                paint.setStrokeWidth(s * .08f);
                c.drawCircle(x, y, s * .4f, paint);
                c.drawLine(x - s * .17f, y, x + s * .17f, y, paint);
                c.drawLine(x, y - s * .17f, x, y + s * .17f, paint);
                break;
            case EDIT:
                paint.setStrokeWidth(s * .08f);
                c.save();
                c.rotate(45, x, y);
                box.set(x - s * .1f, y - s * .38f, x + s * .1f, y + s * .18f);
                c.drawRoundRect(box, s * .03f, s * .03f, paint);
                path.reset();
                path.moveTo(x - s * .1f, y + s * .18f);
                path.lineTo(x, y + s * .38f);
                path.lineTo(x + s * .1f, y + s * .18f);
                c.drawPath(path, paint);
                c.drawLine(x - s * .1f, y - s * .2f, x + s * .1f, y - s * .2f, paint);
                c.restore();
                break;
            case RESIZE: {
                paint.setStrokeWidth(s * .08f);
                float k = s * .34f, a = s * .2f;
                c.drawLine(x + k, y - k, x + k, y - k + a, paint);
                c.drawLine(x + k, y - k, x + k - a, y - k, paint);
                c.drawLine(x - k, y + k, x - k, y + k - a, paint);
                c.drawLine(x - k, y + k, x - k + a, y + k, paint);
                c.drawLine(x - k + s * .06f, y + k - s * .06f, x + k - s * .06f, y - k + s * .06f, paint);
                break;
            }
            case WIDGET: {
                paint.setStrokeWidth(s * .08f);
                float side = s * .3f, gap = s * .06f;
                for (int i = 0; i < 4; i++) {
                    float left = x - gap / 2 - side + (i % 2) * (side + gap), top = y - gap / 2 - side + (i / 2) * (side + gap);
                    box.set(left, top, left + side, top + side);
                    c.drawRoundRect(box, s * .06f, s * .06f, paint);
                }
                break;
            }
            case OPEN:
                paint.setStrokeWidth(s * .08f);
                c.drawLine(x - s * .28f, y + s * .28f, x + s * .28f, y - s * .28f, paint);
                c.drawLine(x + s * .28f, y - s * .28f, x + s * .28f, y - s * .02f, paint);
                c.drawLine(x + s * .28f, y - s * .28f, x + s * .02f, y - s * .28f, paint);
                break;
            case IMAGE: {
                paint.setStrokeWidth(s * .08f);
                box.set(x - s * .38f, y - s * .32f, x + s * .38f, y + s * .32f);
                c.drawRoundRect(box, s * .08f, s * .08f, paint);
                path.reset();
                path.moveTo(x - s * .38f, y + s * .2f);
                path.lineTo(x - s * .12f, y - s * .06f);
                path.lineTo(x + s * .06f, y + s * .12f);
                path.lineTo(x + s * .18f, y);
                path.lineTo(x + s * .38f, y + s * .2f);
                c.drawPath(path, paint);
                c.drawCircle(x + s * .17f, y - s * .15f, s * .05f, paint);
                break;
            }
            case SUN:
                paint.setStrokeWidth(s * .08f);
                c.drawCircle(x, y, s * .17f, paint);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
                    c.drawLine(x + cos * s * .28f, y + sin * s * .28f, x + cos * s * .4f, y + sin * s * .4f, paint);
                }
                break;
            case CHECK:
                paint.setStrokeWidth(s * .1f);
                path.reset();
                path.moveTo(x - s * .25f, y + s * .02f);
                path.lineTo(x - s * .06f, y + s * .2f);
                path.lineTo(x + s * .27f, y - s * .18f);
                c.drawPath(path, paint);
                break;
            case HOME:
                paint.setStrokeWidth(s * .08f);
                path.reset();
                path.moveTo(x - s * .38f, y - s * .02f);
                path.lineTo(x, y - s * .36f);
                path.lineTo(x + s * .38f, y - s * .02f);
                c.drawPath(path, paint);
                path.reset();
                path.moveTo(x - s * .27f, y - s * .1f);
                path.lineTo(x - s * .27f, y + s * .34f);
                path.lineTo(x + s * .27f, y + s * .34f);
                path.lineTo(x + s * .27f, y - s * .1f);
                c.drawPath(path, paint);
                c.drawLine(x, y + s * .34f, x, y + s * .12f, paint);
                break;
            case REFRESH: {
                paint.setStrokeWidth(s * .08f);
                float r = s * .3f;
                box.set(x - r, y - r, x + r, y + r);
                c.drawArc(box, -60, 280, false, paint);
                double a = Math.toRadians(220);
                float ex = x + (float) Math.cos(a) * r, ey = y + (float) Math.sin(a) * r;
                float tx = (float) -Math.sin(a), ty = (float) Math.cos(a), head = s * .15f;
                for (int side = -1; side <= 1; side += 2) {
                    double t = Math.toRadians(35 * side);
                    float bx = tx * (float) Math.cos(t) - ty * (float) Math.sin(t), by = tx * (float) Math.sin(t) + ty * (float) Math.cos(t);
                    c.drawLine(ex, ey, ex - bx * head, ey - by * head, paint);
                }
                break;
            }
            case SWIPE:
                paint.setStrokeWidth(s * .08f);
                c.drawLine(x - s * .36f, y, x + s * .36f, y, paint);
                for (int side = -1; side <= 1; side += 2) {
                    c.drawLine(x + side * s * .36f, y, x + side * s * .22f, y - s * .14f, paint);
                    c.drawLine(x + side * s * .36f, y, x + side * s * .22f, y + s * .14f, paint);
                }
                break;
            case PALETTE:
                paint.setStrokeWidth(s * .08f);
                c.drawCircle(x, y, s * .38f, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(x - s * .14f, y - s * .1f, s * .05f, paint);
                c.drawCircle(x + s * .1f, y - s * .16f, s * .05f, paint);
                c.drawCircle(x + s * .2f, y + s * .06f, s * .05f, paint);
                c.drawCircle(x - s * .1f, y + s * .14f, s * .05f, paint);
                paint.setStyle(Paint.Style.STROKE);
                break;
            case DROP:
                paint.setStrokeWidth(s * .08f);
                path.reset();
                path.moveTo(x, y - s * .4f);
                path.cubicTo(x + s * .1f, y - s * .22f, x + s * .3f, y - s * .08f, x + s * .3f, y + s * .12f);
                box.set(x - s * .3f, y - s * .18f, x + s * .3f, y + s * .42f);
                path.arcTo(box, 0, 180);
                path.cubicTo(x - s * .3f, y - s * .08f, x - s * .1f, y - s * .22f, x, y - s * .4f);
                c.drawPath(path, paint);
                break;
            default:
                c.drawLine(x - s * .26f, y, x + s * .26f, y, paint);
        }
    }
}
