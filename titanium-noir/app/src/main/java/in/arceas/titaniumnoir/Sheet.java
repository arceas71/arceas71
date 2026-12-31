package in.arceas.titaniumnoir;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A card that floats over the launcher: menus, questions, pickers. Tapping outside closes it. */
final class Sheet extends FrameLayout {
    interface Step { int change(int by); }

    /** Called with the number of the option that was chosen. */
    interface Choose { void at(int index); }

    private final Metrics m;
    private final Rect anchor;
    /** Where the card grows out of and shrinks back into, such as the folder it shows. */
    private Rect origin;
    private final Runnable closed;
    private final LinearLayout card;
    private LinearLayout list;
    private EditText field;
    private ValueAnimator entry;
    private boolean placed, gone, high;

    /**
     * @param anchor where the card should appear next to, or null for the lower middle of the screen
     * @param width  card width in units
     * @param closed called once when the card goes away
     */
    Sheet(Context c, Metrics m, Rect anchor, float width, Runnable closed) {
        super(c);
        this.m = m;
        this.anchor = anchor;
        this.closed = closed;
        setBackgroundColor(Ui.alpha(Ui.night, .66f));
        setClickable(true);
        setOnClickListener(v -> dismiss());
        card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        card.setBackground(Ui.glass(m.px(32)));
        card.setElevation(m.px(20));
        card.setPadding(0, m.px(14), 0, m.px(14));
        addView(card, new LayoutParams(m.px(width), LayoutParams.WRAP_CONTENT));
        list = card;
    }

    // ------------------------------------------------------------------ building

    /** The card grows out of this spot and goes back into it, instead of rising from below. */
    Sheet from(Rect where) {
        origin = where;
        return this;
    }

    /** A small heading in capitals, in the accent colour. */
    Sheet title(String s) {
        TextView t = text(s.toUpperCase(java.util.Locale.ROOT), 15, Ui.accent);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setLetterSpacing(.14f);
        t.setPadding(m.px(30), m.px(12), m.px(30), m.px(10));
        list.addView(t);
        return this;
    }

    Sheet note(String s) {
        TextView t = text(s, 18, Ui.soft);
        t.setLineSpacing(0, 1.12f);
        t.setPadding(m.px(30), m.px(6), m.px(30), m.px(16));
        list.addView(t);
        return this;
    }

    Sheet row(String label, Runnable action) { return row(-1, label, action); }

    /** A choice with a small picture in front of it. */
    Sheet row(int glyph, String label, Runnable action) {
        list.addView(line(glyph, label, null, Ui.TEXT, action), new LinearLayout.LayoutParams(-1, m.px(68)));
        return this;
    }

    /** One of several: the circle on the right is filled for the one in use. */
    Sheet choice(String label, String small, boolean on, Runnable action) {
        LinearLayout r = line(-1, label, small, Ui.TEXT, action);
        r.addView(new Radio(getContext(), on), new LinearLayout.LayoutParams(m.px(34), m.px(34)));
        list.addView(r, new LinearLayout.LayoutParams(-1, small == null ? m.px(68) : m.px(82)));
        return this;
    }

    private LinearLayout line(int glyph, String label, String small, int colour, Runnable action) {
        Context c = getContext();
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(m.px(26), 0, m.px(30), 0);
        if (glyph >= 0) {
            Glyph g = new Glyph(c, glyph, colour == Ui.TEXT ? Ui.accent : colour);
            g.setPadding(m.px(10), m.px(10), m.px(10), m.px(10));
            g.setBackground(Ui.well(m, 15, false));
            LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(m.px(46), m.px(46));
            gp.rightMargin = m.px(18);
            r.addView(g, gp);
        }
        LinearLayout words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(text(label, 20, colour));
        if (small != null) {
            TextView t = text(small, 15, Ui.dim);
            t.setPadding(0, m.px(2), 0, 0);
            words.addView(t);
        }
        r.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        r.setOnClickListener(v -> {
            dismiss();
            if (action != null) action.run();
        });
        r.setBackground(Ui.press(m, 20));
        return r;
    }

    /** A thin line between two groups of rows. */
    Sheet divider() {
        View v = new View(getContext());
        v.setBackgroundColor(Ui.alpha(Ui.accent, .16f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, m.px(1)));
        lp.setMargins(m.px(26), m.px(6), m.px(26), m.px(6));
        list.addView(v, lp);
        return this;
    }

    /** A row with a picture, a name and a smaller line under it. */
    Sheet item(Drawable picture, String name, String small, Runnable action) {
        Context c = getContext();
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(m.px(26), m.px(8), m.px(26), m.px(8));
        if (picture != null) {
            ImageView v = new ImageView(c);
            v.setImageDrawable(picture);
            v.setScaleType(ImageView.ScaleType.FIT_CENTER);
            r.addView(v, new LinearLayout.LayoutParams(m.px(76), m.px(64)));
        }
        LinearLayout words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(picture != null ? m.px(16) : m.px(4), 0, 0, 0);
        words.addView(text(name, 19, Ui.TEXT));
        if (small != null) words.addView(text(small, 14, Ui.dim));
        r.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        r.setOnClickListener(v -> {
            dismiss();
            if (action != null) action.run();
        });
        r.setBackground(Ui.press(m, 20));
        list.addView(r, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    /** A label with minus and plus buttons round a number. */
    Sheet stepper(String label, int value, Step step) {
        Context c = getContext();
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(m.px(30), m.px(4), m.px(20), m.px(4));
        r.addView(text(label, 20, Ui.TEXT), new LinearLayout.LayoutParams(0, -2, 1));
        TextView number = text(String.valueOf(value), 22, 0xFFFFFFFF);
        number.setGravity(Gravity.CENTER);
        Glyph minus = new Glyph(c, Glyph.MINUS, Ui.accent), plus = new Glyph(c, Glyph.PLUS, Ui.accent);
        minus.setOnClickListener(v -> number.setText(String.valueOf(step.change(-1))));
        plus.setOnClickListener(v -> number.setText(String.valueOf(step.change(1))));
        minus.setBackground(Ui.pressed(m, 36));
        plus.setBackground(Ui.pressed(m, 36));
        r.addView(minus, new LinearLayout.LayoutParams(m.px(72), m.px(72)));
        r.addView(number, new LinearLayout.LayoutParams(m.px(56), -2));
        r.addView(plus, new LinearLayout.LayoutParams(m.px(72), m.px(72)));
        list.addView(r);
        return this;
    }

    /** Two buttons side by side; the second, the one that does the job, is filled with the accent. */
    Sheet buttons(String left, Runnable onLeft, String right, Runnable onRight) {
        LinearLayout r = new LinearLayout(getContext());
        r.setPadding(m.px(20), m.px(8), m.px(20), m.px(4));
        for (int i = 0; i < 2; i++) {
            Runnable action = i == 0 ? onLeft : onRight;
            TextView t = text(i == 0 ? left : right, 20, i == 0 ? Ui.soft : 0xFF06101F);
            t.setGravity(Gravity.CENTER);
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            t.setOnClickListener(v -> {
                dismiss();
                if (action != null) action.run();
            });
            if (i == 0) {
                t.setBackground(Ui.pressed(m, 28));
            } else {
                GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{Ui.light, Ui.accent, Ui.deep});
                g.setCornerRadius(m.px(30));
                t.setBackground(g);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, m.px(60), 1);
            lp.setMargins(m.px(6), 0, m.px(6), 0);
            r.addView(t, lp);
        }
        list.addView(r);
        return this;
    }

    Sheet input(String initial, String hint) {
        high = true;
        field = new EditText(getContext());
        field.setSingleLine();
        field.setText(initial);
        field.setHint(hint);
        field.setSelectAllOnFocus(true);
        field.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px(21));
        field.setTextColor(Ui.TEXT);
        field.setHintTextColor(Ui.alpha(Ui.dim, .7f));
        field.setHighlightColor(Ui.alpha(Ui.accent, .35f));
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Ui.alpha(Ui.night, .55f));
        g.setCornerRadius(m.px(20));
        g.setStroke(Math.max(1, m.px(1.5f)), Ui.alpha(Ui.accent, .45f));
        field.setBackground(g);
        field.setPadding(m.px(22), m.px(14), m.px(22), m.px(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(m.px(24), m.px(8), m.px(24), m.px(12));
        list.addView(field, lp);
        return this;
    }

    /**
     * A row of options, each a picture with its name under it; the one in use has a ring round it. Returns the
     * pictures, so they can be filled in later when they take a moment to draw.
     */
    ImageView[] strip(String[] names, int selected, Choose pick) {
        Context c = getContext();
        LinearLayout r = new LinearLayout(c);
        r.setPadding(m.px(12), m.px(4), m.px(12), m.px(10));
        ImageView[] pictures = new ImageView[names.length];
        for (int i = 0; i < names.length; i++) {
            int index = i;
            boolean on = i == selected;
            LinearLayout cell = new LinearLayout(c);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(0, m.px(10), 0, m.px(8));
            FrameLayout frame = new FrameLayout(c);
            GradientDrawable ring = new GradientDrawable();
            ring.setCornerRadius(m.px(26));
            if (on) {
                ring.setColor(Ui.alpha(Ui.accent, .12f));
                ring.setStroke(Math.max(2, m.px(2.5f)), Ui.accent);
            }
            frame.setBackground(ring);
            pictures[i] = new ImageView(c);
            pictures[i].setScaleType(ImageView.ScaleType.FIT_CENTER);
            frame.addView(pictures[i], new FrameLayout.LayoutParams(m.px(76), m.px(76), Gravity.CENTER));
            cell.addView(frame, new LinearLayout.LayoutParams(m.px(96), m.px(96)));
            TextView t = text(names[i], 15, on ? Ui.accent : Ui.soft);
            if (on) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            t.setGravity(Gravity.CENTER);
            t.setSingleLine();
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
            tp.topMargin = m.px(8);
            cell.addView(t, tp);
            cell.setOnClickListener(v -> {
                dismiss();
                if (pick != null) pick.at(index);
            });
            r.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        list.addView(r);
        return pictures;
    }

    /** A row of colours to choose from; the one in use has a tick. */
    Sheet swatches(int[] hues, String[] names, int selected, Choose pick) {
        Context c = getContext();
        LinearLayout r = new LinearLayout(c);
        r.setPadding(m.px(12), m.px(4), m.px(12), m.px(10));
        for (int i = 0; i < hues.length; i++) {
            int index = i;
            LinearLayout cell = new LinearLayout(c);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(0, m.px(10), 0, m.px(8));
            cell.addView(new Swatch(c, hues[i], i == selected), new LinearLayout.LayoutParams(m.px(76), m.px(76)));
            TextView t = text(names[i], 15, i == selected ? Ui.accent : Ui.soft);
            t.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
            tp.topMargin = m.px(8);
            cell.addView(t, tp);
            cell.setOnClickListener(v -> {
                dismiss();
                if (pick != null) pick.at(index);
            });
            r.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        }
        list.addView(r);
        return this;
    }

    /** Everything added after this scrolls inside a box of the given height. */
    Sheet scroll(float height) {
        ScrollView s = new ScrollView(getContext());
        s.setVerticalScrollBarEnabled(false);
        LinearLayout inner = new LinearLayout(getContext());
        inner.setOrientation(LinearLayout.VERTICAL);
        s.addView(inner, new ViewGroup.LayoutParams(-1, -2));
        card.addView(s, new LinearLayout.LayoutParams(-1, m.px(height)));
        list = inner;
        return this;
    }

    Sheet add(View v) {
        list.addView(v);
        return this;
    }

    String text() { return field == null ? "" : field.getText().toString(); }

    // ------------------------------------------------------------------ showing

    void show(ViewGroup parent) {
        parent.addView(this, new LayoutParams(-1, -1));
        setAlpha(0f);
        animate().alpha(1f).setDuration(150).start();
        if (field != null) postDelayed(() -> {
            field.requestFocus();
            getContext().getSystemService(InputMethodManager.class).showSoftInput(field, 0);
        }, 220);
    }

    void dismiss() {
        if (gone) return;
        gone = true;
        if (field != null) getContext().getSystemService(InputMethodManager.class)
                .hideSoftInputFromWindow(field.getWindowToken(), 0);
        if (entry != null) entry.cancel();
        card.animate().cancel();
        card.animate().scaleX(origin != null ? .6f : .94f).scaleY(origin != null ? .6f : .94f)
                .setDuration(130).setInterpolator(Motion.IN).start();
        animate().alpha(0f).setDuration(130).withEndAction(() -> {
            ViewGroup p = (ViewGroup) getParent();
            if (p != null) p.removeView(this);
        }).start();
        if (closed != null) closed.run();
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (placed || card.getHeight() == 0 || gone) return;
        placed = true;
        int w = getWidth(), h = getHeight(), cw = card.getWidth(), ch = card.getHeight(), edge = m.px(24);
        float x = (w - cw) / 2f, y = h - ch - m.px(150);
        if (high) {
            y = m.statusBar + m.px(150);
        } else if (anchor != null) {
            x = Math.max(edge, Math.min(w - cw - edge, anchor.centerX() - cw / 2f));
            float below = anchor.bottom + m.px(10);
            y = below + ch <= h - m.px(90) ? below : Math.max(m.statusBar + edge, anchor.top - ch - m.px(10));
        }
        card.setTranslationX(x);
        card.setTranslationY(y);
        if (origin != null) {
            // Grows out of the folder or app it belongs to.
            card.setPivotX(origin.centerX() - x);
            card.setPivotY(origin.centerY() - y);
            entry = Motion.pop(card, .3f, 380, 0, .74f);
        } else {
            // Rises a little and settles.
            card.setPivotX(cw / 2f);
            card.setPivotY(ch);
            card.setTranslationY(y + m.px(34));
            card.animate().translationY(y).setDuration(320).setInterpolator(Motion.OUT).start();
            entry = Motion.pop(card, .92f, 320, 0, .74f);
        }
        // The rows follow one after the other.
        int n = Math.min(card.getChildCount(), 9);
        for (int i = 0; i < n; i++) {
            View row = card.getChildAt(i);
            row.setAlpha(0f);
            row.setTranslationY(m.px(12));
            row.animate().alpha(1f).translationY(0f).setStartDelay(60 + i * 28L).setDuration(260)
                    .setInterpolator(Motion.OUT).start();
        }
    }

    // ------------------------------------------------------------------ small helpers

    private TextView text(String s, float size, int colour) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px(size));
        t.setTextColor(colour);
        return t;
    }

    /** The circle at the end of a choice: filled with the accent and ticked for the one in use, a thin ring for the rest. */
    private static final class Radio extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean on;

        Radio(Context c, boolean on) {
            super(c);
            this.on = on;
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) * .78f;
            if (on) {
                paint.setStyle(Paint.Style.FILL);
                paint.setShader(new LinearGradient(cx, cy - r, cx, cy + r, Ui.light, Ui.deep, Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, r, paint);
                paint.setShader(null);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(r * .24f);
                paint.setColor(0xFF06101F);
                c.drawLine(cx - r * .38f, cy + r * .02f, cx - r * .1f, cy + r * .3f, paint);
                c.drawLine(cx - r * .1f, cy + r * .3f, cx + r * .4f, cy - r * .3f, paint);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.5f, r * .12f));
                paint.setColor(Ui.alpha(Ui.soft, .4f));
                c.drawCircle(cx, cy, r, paint);
            }
        }
    }

    /** A disc of one accent colour; ticked when it is the one in use. */
    private static final class Swatch extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int hue;
        private final boolean on;

        Swatch(Context c, int hue, boolean on) {
            super(c);
            this.hue = hue;
            this.on = on;
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) * .74f;
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                    new int[]{Ui.hsl(hue, 1f, .82f), Ui.hsl(hue, .95f, .64f), Ui.hsl(hue, .8f, .42f)},
                    new float[]{0f, .5f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, cx * .06f));
            if (on) {
                paint.setColor(0xFFFFFFFF);
                c.drawCircle(cx, cy, Math.min(cx, cy) * .93f, paint);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(r * .2f);
                paint.setColor(0xFF06101F);
                c.drawLine(cx - r * .36f, cy + r * .02f, cx - r * .08f, cy + r * .3f, paint);
                c.drawLine(cx - r * .08f, cy + r * .3f, cx + r * .4f, cy - r * .28f, paint);
            } else {
                paint.setColor(Ui.alpha(0xFFFFFF, .3f));
                c.drawCircle(cx, cy, r, paint);
            }
        }
    }
}
