package in.arceas.titaniumnoir;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.View;

/**
 * How everything looks, in one place: the colours, the panes of dark glass that every card is made of, and the
 * small buzzes under the finger. One accent colour runs through all of it, and the glass takes a faint tint of it.
 */
final class Ui {
    private Ui() {}

    /** The accents to choose from: a name and a hue in degrees. The first is the one the launcher starts with. */
    static final String[] NAMES = {"Ice", "Violet", "Mint", "Amber", "Rose"};
    static final int[] HUES = {214, 262, 160, 36, 342};

    /** The chosen accent, an index into NAMES. */
    static int theme;
    /** Text on the glass: bright, softer and dim. */
    static final int TEXT = 0xFFF4F8FF;
    static int soft, dim;
    /** The accent: bright (lines, lit letters), light (small text) and deep (the fill of a button). */
    static int accent, light, deep;
    /** The three tones of the glass, from the lit corner to the far one, and the dark behind everything. */
    static int glassLit, glassMid, glassFar, night;
    /** What a destructive choice is coloured with. */
    static final int DANGER = 0xFFFF6B7A;

    static {
        theme(0);
    }

    /** Chooses the accent and works out every colour that depends on it. */
    static void theme(int index) {
        theme = Math.max(0, Math.min(HUES.length - 1, index));
        float h = HUES[theme];
        accent = hsl(h, 1f, .72f);
        light = hsl(h, .9f, .85f);
        deep = hsl(h, .78f, .55f);
        soft = hsl(h, .30f, .79f);
        dim = hsl(h, .18f, .60f);
        glassLit = hsl(h, .46f, .22f);
        glassMid = hsl(h, .50f, .125f);
        glassFar = hsl(h, .56f, .07f);
        night = hsl(h, .60f, .03f);
    }

    /** Reads the accent that was chosen last time. */
    static void load(SharedPreferences prefs) {
        theme(prefs.getInt("accent", 0));
    }

    static void save(SharedPreferences prefs, int index) {
        prefs.edit().putInt("accent", index).apply();
        theme(index);
    }

    /** The same colour with another opacity, 0 to 1. */
    static int alpha(int colour, float k) {
        return Math.round(255 * Math.max(0f, Math.min(1f, k))) << 24 | (colour & 0xFFFFFF);
    }

    static int mix(int a, int b, float k) {
        int out = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int x = (a >>> shift) & 255, y = (b >>> shift) & 255;
            out |= Math.round(x + (y - x) * k) << shift;
        }
        return out;
    }

    /** Hue in degrees, saturation and lightness from 0 to 1. */
    static int hsl(float h, float s, float l) {
        float c = (1 - Math.abs(2 * l - 1)) * s, x = c * (1 - Math.abs((h / 60f) % 2 - 1)), m = l - c / 2;
        float r, g, b;
        int sector = (int) (((h % 360) + 360) % 360 / 60);
        switch (sector) {
            case 0: r = c; g = x; b = 0; break;
            case 1: r = x; g = c; b = 0; break;
            case 2: r = 0; g = c; b = x; break;
            case 3: r = 0; g = x; b = c; break;
            case 4: r = x; g = 0; b = c; break;
            default: r = c; g = 0; b = x; break;
        }
        return Color.rgb(Math.round((r + m) * 255), Math.round((g + m) * 255), Math.round((b + m) * 255));
    }

    // ------------------------------------------------------------------ glass

    /** A pane of dark glass with every corner round. */
    static Drawable glass(float radius) { return new Glass(radius, radius, radius, radius, 1f); }

    /** A pane with only the top corners round, for something that comes up from the bottom edge. */
    static Drawable glassTop(float radius) { return new Glass(radius, radius, 0, 0, 1f); }

    /** A thin pane as round as it can be, a search bar or a button. */
    static Drawable pill(float strength) { return new Glass(-1, -1, -1, -1, strength); }

    /** A pane that is not quite opaque, for things that sit straight on the wallpaper. */
    static Drawable veil(float radius, float strength) { return new Glass(radius, radius, radius, radius, strength); }

    /**
     * Dark glass: a blue-black fill that is lighter at the lit corner, a soft sheen across the top and a thin
     * edge that catches the light at two corners.
     */
    static final class Glass extends Drawable {
        private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG), shine = new Paint(Paint.ANTI_ALIAS_FLAG),
                rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shape = new Path(), edge = new Path();
        private final RectF box = new RectF();
        /** Radii in pixels, clockwise from the top left; a negative one means fully round. */
        private final float[] want;
        private final float[] radii = new float[8];
        private final float strength;
        private float line = 1f;
        private int opacity = 255;

        Glass(float tl, float tr, float br, float bl, float strength) {
            want = new float[]{tl, tr, br, bl};
            this.strength = strength;
            rim.setStyle(Paint.Style.STROKE);
        }

        @Override protected void onBoundsChange(Rect b) {
            if (b.isEmpty()) return;
            float round = Math.min(b.width(), b.height()) / 2f;
            for (int i = 0; i < 4; i++) {
                float r = Math.min(round, want[i] < 0 ? round : want[i]);
                radii[i * 2] = radii[i * 2 + 1] = r;
            }
            line = Math.max(1f, Math.min(b.width(), b.height()) * .006f + .5f);
            float k = strength;
            body.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                    new int[]{alpha(glassLit, .96f * k), alpha(glassMid, .96f * k), alpha(glassFar, .97f * k)},
                    new float[]{0f, .5f, 1f}, Shader.TileMode.CLAMP));
            shine.setShader(new LinearGradient(0, b.top, 0, b.top + b.height() * .6f,
                    new int[]{alpha(0xFFFFFF, .13f * k), alpha(accent, .035f * k), alpha(accent, 0f)},
                    new float[]{0f, .45f, 1f}, Shader.TileMode.CLAMP));
            rim.setStrokeWidth(line);
            rim.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                    new int[]{alpha(0xFFFFFF, .55f * k), alpha(accent, .18f * k), alpha(0xFFFFFF, .06f * k), alpha(accent, .30f * k)},
                    new float[]{0f, .34f, .7f, 1f}, Shader.TileMode.CLAMP));
            box.set(b);
            shape.reset();
            shape.addRoundRect(box, radii, Path.Direction.CW);
            float half = line / 2f;
            box.set(b.left + half, b.top + half, b.right - half, b.bottom - half);
            float[] inner = new float[8];
            for (int i = 0; i < 8; i++) inner[i] = Math.max(0f, radii[i] - half);
            edge.reset();
            edge.addRoundRect(box, inner, Path.Direction.CW);
        }

        @Override public void draw(Canvas c) {
            if (getBounds().isEmpty()) return;
            body.setAlpha(opacity);
            shine.setAlpha(opacity);
            rim.setAlpha(opacity);
            c.drawPath(shape, body);
            c.drawPath(shape, shine);
            c.drawPath(edge, rim);
        }

        @Override public void getOutline(Outline outline) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            boolean same = radii[0] == radii[2] && radii[2] == radii[4] && radii[4] == radii[6];
            if (same) outline.setRoundRect(b, radii[0]);
            else outline.setConvexPath(shape);
            outline.setAlpha(Math.min(1f, strength));
        }

        @Override public void setAlpha(int a) {
            opacity = a;
            invalidateSelf();
        }

        @Override public void setColorFilter(ColorFilter f) { }

        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * The dark behind the app drawer: the wallpaper shows through, dimmer toward the bottom, with a soft wash of the
     * accent colour spilling from the top left corner.
     */
    static Drawable backdrop() { return new Backdrop(); }

    private static final class Backdrop extends Drawable {
        private final Paint dark = new Paint(), wash = new Paint();

        @Override protected void onBoundsChange(Rect b) {
            if (b.isEmpty()) return;
            dark.setShader(new LinearGradient(0, b.top, 0, b.bottom,
                    new int[]{alpha(night, .56f), alpha(night, .74f), alpha(night, .90f)}, new float[]{0f, .5f, 1f}, Shader.TileMode.CLAMP));
            wash.setShader(new android.graphics.RadialGradient(b.left + b.width() * .2f, b.top, b.height() * .62f,
                    new int[]{alpha(accent, .24f), alpha(accent, .07f), alpha(accent, 0f)}, new float[]{0f, .45f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            c.drawRect(b, dark);
            c.drawRect(b, wash);
        }

        @Override public void setAlpha(int a) { }

        @Override public void setColorFilter(ColorFilter f) { }

        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** What a row looks like under a finger: a soft rounded patch of the accent, inset from the card's edges. */
    static Drawable press(Metrics m, float radius) {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable on = new GradientDrawable();
        on.setColor(alpha(accent, .20f));
        on.setCornerRadius(m.px(radius));
        s.addState(new int[]{android.R.attr.state_pressed}, new InsetDrawable(on, m.px(10), m.px(2), m.px(10), m.px(2)));
        s.addState(new int[]{}, new ColorDrawable(0));
        return s;
    }

    /** The same patch for something that is not a full row, such as a tool in the edit bar. */
    static Drawable pressed(Metrics m, float radius) {
        StateListDrawable s = new StateListDrawable();
        GradientDrawable on = new GradientDrawable();
        on.setColor(alpha(accent, .20f));
        on.setCornerRadius(m.px(radius));
        s.addState(new int[]{android.R.attr.state_pressed}, on);
        s.addState(new int[]{}, new ColorDrawable(0));
        return s;
    }

    /** A small rounded square with a thin accent edge, the well a picture or a symbol sits in. */
    static Drawable well(Metrics m, float radius, boolean lit) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{alpha(lit ? accent : light, lit ? .34f : .16f), alpha(accent, lit ? .12f : .05f)});
        g.setCornerRadius(m.px(radius));
        g.setStroke(Math.max(1, m.px(1.2f)), alpha(accent, lit ? .55f : .28f));
        return g;
    }

    // ------------------------------------------------------------------ feel

    /** A light tick, for moving from one place to the next. */
    static void tick(View v) {
        buzz(v, HapticFeedbackConstants.CLOCK_TICK);
    }

    /** A firm press, for picking something up. */
    static void thud(View v) {
        buzz(v, HapticFeedbackConstants.LONG_PRESS);
    }

    /** A short confirmation, for putting something down. */
    static void confirm(View v) {
        buzz(v, Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private static void buzz(View v, int kind) {
        if (v == null || !v.isAttachedToWindow()) return;
        try {
            v.performHapticFeedback(kind);
        } catch (RuntimeException ignored) {
            // a phone without a motor, or one that has it switched off, is fine
        }
    }
}
