package in.arceas.titaniumnoir;

import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Build;

/** Draws any app's own icon as raised titanium on an obsidian rounded square. */
final class Titanium {
    private Titanium() {}

    static Bitmap render(Drawable icon, int s) {
        Bitmap out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float rad = s * 0.22f;
        RectF box = new RectF(0, 0, s, s);

        p.setShader(new LinearGradient(0, 0, s, s, new int[]{0xFF232B36, 0xFF0B1020, 0xFF05060D},
                new float[]{0, .38f, 1}, Shader.TileMode.CLAMP));
        c.drawRoundRect(box, rad, rad, p);

        Path clip = new Path();
        clip.addRoundRect(box, rad, rad, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        Path wave = new Path();
        wave.moveTo(0, s * .58f);
        wave.cubicTo(s * .28f, s * .30f, s * .55f, s * .74f, s, s * .34f);
        wave.lineTo(s, 0);
        wave.lineTo(0, 0);
        wave.close();
        p.setShader(new LinearGradient(0, 0, s * .4f, s, new int[]{0x8C4E627B, 0x26131922, 0x408B9BAF},
                new float[]{0, .6f, 1}, Shader.TileMode.CLAMP));
        c.drawPath(wave, p);
        c.restore();

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * .013f);
        p.setShader(new LinearGradient(0, 0, s, s, new int[]{0xFFD2DEED, 0x804E627B, 0xFF232B36, 0xFF8B9BAF},
                new float[]{0, .35f, .75f, 1}, Shader.TileMode.CLAMP));
        float in = s * .008f;
        c.drawRoundRect(new RectF(in, in, s - in, s - in), rad - in, rad - in, p);

        Bitmap[] logo = logo(icon, s);
        if (logo[0] != null) emboss(c, logo[0], null, s);
        else {
            c.save();
            c.clipPath(clip);
            c.drawBitmap(logo[1], 0, 0, null);
            c.restore();
            c.drawRoundRect(new RectF(in, in, s - in, s - in), rad - in, rad - in, p); // rim goes back on top
        }
        return out;
    }

    private static Bitmap draw(Drawable d, int s, float scale) {
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        int full = Math.round(s * scale), off = (s - full) / 2;
        d.setBounds(off, off, off + full, off + full);
        d.draw(new Canvas(b));
        return b;
    }

    private static int[] pixels(Bitmap b) {
        int[] px = new int[b.getWidth() * b.getHeight()];
        b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        return px;
    }

    /** {shape, detail}: the symbol's mask and, for picture-like icons, its titanium relief (else null). */
    private static Bitmap[] logo(Drawable icon, int s) {
        int[] art;
        Drawable layer = null;
        if (icon instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable a = (AdaptiveIconDrawable) icon;
            Bitmap both = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(both);
            for (Drawable d : new Drawable[]{a.getBackground(), a.getForeground()}) {
                if (d != null) c.drawBitmap(draw(d, s, 1.5f), 0, 0, null);
            }
            art = pixels(both);
            if (Build.VERSION.SDK_INT >= 33) layer = a.getMonochrome();
            if (layer == null) layer = a.getForeground();
        } else {
            art = pixels(draw(icon, s, 1f));
        }
        int[] m = null;
        if (layer != null) {
            int[] px = pixels(draw(layer, s, 1.5f));
            float cov = Symbol.coverage(px);
            if (cov > 0.03f && cov < 0.6f && !Symbol.solid(px, s)) m = px;
        }
        if (m == null) {
            int[] cut = Symbol.fromArt(art, s);
            if (cut != null && !Symbol.solid(cut, s)) m = cut;
        }
        if (m != null) return fit(m, s, .56f);
        // No clean symbol: keep the whole picture and recolour it.
        return new Bitmap[]{null, Bitmap.createBitmap(Symbol.relief(art, art), s, s, Bitmap.Config.ARGB_8888)};
    }

    private static Bitmap[] fit(int[] px, int s, float share) {
        Rect r = new Rect(s, s, 0, 0);
        for (int y = 0; y < s; y++)
            for (int x = 0; x < s; x++)
                if ((px[y * s + x] >>> 24) > 40) r.union(x, y, x + 1, y + 1);
        Bitmap out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        if (r.left < r.right) {
            float k = s * share / Math.max(r.width(), r.height());
            float w = r.width() * k, h = r.height() * k;
            new Canvas(out).drawBitmap(Bitmap.createBitmap(px, s, s, Bitmap.Config.ARGB_8888), r,
                    new RectF((s - w) / 2, (s - h) / 2, (s + w) / 2, (s + h) / 2),
                    new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        }
        return new Bitmap[]{out, null};
    }

    private static void emboss(Canvas c, Bitmap mask, Bitmap detail, int s) {
        Paint blur = new Paint(Paint.ANTI_ALIAS_FLAG);
        blur.setMaskFilter(new BlurMaskFilter(s * .02f, BlurMaskFilter.Blur.NORMAL));
        int[] off = new int[2];
        Bitmap shadow = mask.extractAlpha(blur, off);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xD9000000);
        c.drawBitmap(shadow, off[0] + s * .015f, off[1] + s * .025f, p);

        if (detail != null) c.drawBitmap(detail, 0, 0, null);
        else c.drawBitmap(tint(mask, s, new LinearGradient(s * .2f, s * .2f, s * .8f, s * .8f,
                new int[]{0xFFD2DEED, 0xFF8B9BAF, 0xFF4E627B, 0xFFD2DEED, 0xFF4E627B},
                new float[]{0, .38f, .52f, .62f, 1}, Shader.TileMode.CLAMP)), 0, 0, null);

        c.drawBitmap(rim(mask, s, s * .012f, 0xE6FFFFFF), 0, 0, null);  // upper-left highlight
        c.drawBitmap(rim(mask, s, -s * .012f, 0x8005060D), 0, 0, null); // lower-right bevel
    }

    private static Bitmap tint(Bitmap mask, int s, Shader shader) {
        Bitmap b = mask.copy(Bitmap.Config.ARGB_8888, true);
        Paint p = new Paint();
        p.setShader(shader);
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        new Canvas(b).drawRect(0, 0, s, s, p);
        return b;
    }

    private static Bitmap rim(Bitmap mask, int s, float shift, int color) {
        Bitmap b = mask.copy(Bitmap.Config.ARGB_8888, true);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        new Canvas(b).drawBitmap(mask, shift, shift, p);
        return tint(b, s, new LinearGradient(0, 0, 1, 1, color, color, Shader.TileMode.CLAMP));
    }
}
