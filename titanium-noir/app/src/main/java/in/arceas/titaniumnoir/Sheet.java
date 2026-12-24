package in.arceas.titaniumnoir;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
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
        setBackgroundColor(0x8C000000);
        setClickable(true);
        setOnClickListener(v -> dismiss());
        card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFA2A3340, 0xFA0B1020, 0xFA05060D});
        g.setCornerRadius(m.px(28));
        g.setStroke(Math.max(1, m.px(1.5f)), 0x884E627B);
        card.setBackground(g);
        card.setPadding(0, m.px(10), 0, m.px(10));
        addView(card, new LayoutParams(m.px(width), LayoutParams.WRAP_CONTENT));
        list = card;
    }

    // ------------------------------------------------------------------ building

    /** The card grows out of this spot and goes back into it, instead of rising from below. */
    Sheet from(Rect where) {
        origin = where;
        return this;
    }

    Sheet title(String s) {
        TextView t = text(s, 17, 0xFF8B9BAF);
        t.setPadding(m.px(26), m.px(12), m.px(26), m.px(8));
        list.addView(t);
        return this;
    }

    Sheet note(String s) {
        TextView t = text(s, 18, 0xFFC9D3E2);
        t.setPadding(m.px(26), m.px(6), m.px(26), m.px(14));
        list.addView(t);
        return this;
    }

    Sheet row(String label, Runnable action) {
        TextView t = text(label, 19, 0xFFEEF3FA);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(m.px(26), 0, m.px(26), 0);
        t.setOnClickListener(v -> {
            dismiss();
            if (action != null) action.run();
        });
        press(t);
        list.addView(t, new LinearLayout.LayoutParams(-1, m.px(62)));
        return this;
    }

    /** A thin line between two groups of rows. */
    Sheet divider() {
        View v = new View(getContext());
        v.setBackgroundColor(0x334E627B);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, m.px(1)));
        lp.setMargins(m.px(22), m.px(4), m.px(22), m.px(4));
        list.addView(v, lp);
        return this;
    }

    /** A row with a picture, a name and a smaller line under it. */
    Sheet item(Drawable picture, String name, String small, Runnable action) {
        Context c = getContext();
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(m.px(22), m.px(8), m.px(22), m.px(8));
        if (picture != null) {
            ImageView v = new ImageView(c);
            v.setImageDrawable(picture);
            v.setScaleType(ImageView.ScaleType.FIT_CENTER);
            r.addView(v, new LinearLayout.LayoutParams(m.px(76), m.px(64)));
        }
        LinearLayout words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(picture != null ? m.px(16) : m.px(4), 0, 0, 0);
        words.addView(text(name, 18, 0xFFEEF3FA));
        if (small != null) words.addView(text(small, 14, 0xFF8B9BAF));
        r.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        r.setOnClickListener(v -> {
            dismiss();
            if (action != null) action.run();
        });
        press(r);
        list.addView(r, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    /** A label with minus and plus buttons round a number. */
    Sheet stepper(String label, int value, Step step) {
        Context c = getContext();
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(m.px(26), m.px(4), m.px(18), m.px(4));
        r.addView(text(label, 19, 0xFFEEF3FA), new LinearLayout.LayoutParams(0, -2, 1));
        TextView number = text(String.valueOf(value), 21, 0xFFFFFFFF);
        number.setGravity(Gravity.CENTER);
        Glyph minus = new Glyph(c, Glyph.MINUS, 0xFFD2DEED), plus = new Glyph(c, Glyph.PLUS, 0xFFD2DEED);
        minus.setOnClickListener(v -> number.setText(String.valueOf(step.change(-1))));
        plus.setOnClickListener(v -> number.setText(String.valueOf(step.change(1))));
        press(minus);
        press(plus);
        r.addView(minus, new LinearLayout.LayoutParams(m.px(72), m.px(72)));
        r.addView(number, new LinearLayout.LayoutParams(m.px(56), -2));
        r.addView(plus, new LinearLayout.LayoutParams(m.px(72), m.px(72)));
        list.addView(r);
        return this;
    }

    /** Two buttons side by side. */
    Sheet buttons(String left, Runnable onLeft, String right, Runnable onRight) {
        LinearLayout r = new LinearLayout(getContext());
        r.setPadding(m.px(10), m.px(6), m.px(10), 0);
        for (int i = 0; i < 2; i++) {
            Runnable action = i == 0 ? onLeft : onRight;
            TextView t = text(i == 0 ? left : right, 19, i == 0 ? 0xFFB8C4D6 : 0xFFFFFFFF);
            t.setGravity(Gravity.CENTER);
            if (i == 1) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            t.setOnClickListener(v -> {
                dismiss();
                if (action != null) action.run();
            });
            press(t);
            r.addView(t, new LinearLayout.LayoutParams(0, m.px(60), 1));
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
        field.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px(20));
        field.setTextColor(0xFFEEF3FA);
        field.setHintTextColor(0x808B9BAF);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x55000000);
        g.setCornerRadius(m.px(18));
        g.setStroke(Math.max(1, m.px(1.5f)), 0x664E627B);
        field.setBackground(g);
        field.setPadding(m.px(20), m.px(12), m.px(20), m.px(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(m.px(20), m.px(8), m.px(20), m.px(10));
        list.addView(field, lp);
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
        animate().alpha(1f).setDuration(130).start();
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
    }

    // ------------------------------------------------------------------ small helpers

    private TextView text(String s, float size, int colour) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px(size));
        t.setTextColor(colour);
        return t;
    }

    private static void press(View v) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(0x26D2DEED));
        s.addState(new int[]{}, new ColorDrawable(0));
        v.setBackground(s);
    }
}
