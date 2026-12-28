package in.arceas.titaniumnoir;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The small card that opens right beside an app you hold, the way the Realme home screen does it:
 * the app stays lit and grows a little, everything else dims, and the choices sit next to it.
 */
final class Popup extends FrameLayout {
    private final Metrics m;
    private final View original;
    private final Rect fallback;
    private final Runnable closed;
    private final View scrim;
    private final LinearLayout card;
    private Rect anchor;
    private ImageView held;
    private ValueAnimator entry, lift;
    private boolean placed, gone, stand, below = true;
    /** Whether the held app goes back to being visible when the card goes (it does not when it is picked up instead). */
    private boolean restore = true;

    /**
     * @param from     the view that was held, to show lit beside the card, or null
     * @param fallback where to put the card when there is no view to show, or null for the middle
     * @param closed   called once when the card goes away
     */
    Popup(Context c, Metrics m, View from, Rect fallback, Runnable closed) {
        super(c);
        this.m = m;
        this.original = from;
        this.fallback = fallback;
        this.closed = closed;
        setClickable(true);
        setOnClickListener(v -> dismiss());

        scrim = new View(c);
        scrim.setBackgroundColor(0x7006080F);
        addView(scrim, new LayoutParams(-1, -1));

        card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFC283241, 0xFC0C111B});
        g.setCornerRadius(m.px(30));
        g.setStroke(Math.max(1, m.px(1.5f)), 0x704E627B);
        card.setBackground(g);
        card.setClipToOutline(true);
        card.setPadding(0, m.px(8), 0, m.px(8));
        card.setMinimumWidth(m.px(340));
        addView(card, new LayoutParams(-2, -2));
    }

    // ------------------------------------------------------------------ building

    /** A choice: a small picture, then its name. A picture of its own wins over the line drawing. */
    Popup row(int glyph, Drawable picture, String label, Runnable action) {
        Context c = getContext();
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(m.px(26), 0, m.px(30), 0);
        View pic;
        if (picture != null) {
            ImageView v = new ImageView(c);
            v.setImageDrawable(picture);
            v.setScaleType(ImageView.ScaleType.FIT_CENTER);
            pic = v;
        } else {
            pic = new Glyph(c, glyph, 0xFFD2DEED);
        }
        r.addView(pic, new LinearLayout.LayoutParams(m.px(32), m.px(32)));
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px(20));
        t.setTextColor(0xFFEEF3FA);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setMaxWidth(m.px(330)); // a long name is cut short, it does not stretch the card
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.leftMargin = m.px(18);
        r.addView(t, tp);
        r.setOnClickListener(v -> {
            dismiss();
            if (action != null) action.run();
        });
        StateListDrawable press = new StateListDrawable();
        press.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(0x26D2DEED));
        press.addState(new int[]{}, new ColorDrawable(0));
        r.setBackground(press);
        card.addView(r, new LinearLayout.LayoutParams(-1, m.px(64)));
        return this;
    }

    Popup row(int glyph, String label, Runnable action) { return row(glyph, null, label, action); }

    /** A thin line between two groups of choices. */
    Popup divider() {
        // A plain View asked to be "as wide as the card" takes all the room there is, and the card, which
        // is meant to be as wide as its words, grows to the width of the screen. This one asks for no width.
        View v = new View(getContext()) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                setMeasuredDimension(MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(widthSpec) : 0,
                        Math.max(1, m.px(1)));
            }
        };
        v.setBackgroundColor(0x334E627B);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, m.px(1)));
        lp.setMargins(m.px(22), m.px(4), m.px(22), m.px(4));
        card.addView(v, lp);
        return this;
    }

    // ------------------------------------------------------------------ showing

    void show(ViewGroup parent) { show(parent, true); }

    /**
     * @param lit true to show the held app lit beside the card at once. When the finger is still down the system's
     *            own picture of the app is there instead, and this waits for {@link #lit()}.
     */
    void show(ViewGroup parent, boolean lit) {
        int[] origin = new int[2];
        parent.getLocationOnScreen(origin);
        if (original != null && original.isAttachedToWindow() && original.getWidth() > 0 && original.getHeight() > 0) {
            int[] at = new int[2];
            original.getLocationOnScreen(at);
            anchor = new Rect(at[0] - origin[0], at[1] - origin[1],
                    at[0] - origin[0] + original.getWidth(), at[1] - origin[1] + original.getHeight());
            stand = true;
        } else if (fallback != null) {
            anchor = new Rect(fallback);
        }
        parent.addView(this, new LayoutParams(-1, -1));
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(170).start();
        if (lit) lit();
    }

    /** The finger has gone up: the held app is shown lit where it was, standing in for the picture that followed the finger. */
    void lit() {
        if (!stand || held != null || gone || anchor == null) return;
        Bitmap picture = original instanceof Tile ? ((Tile) original).picture() : snapshot(original);
        held = new ImageView(getContext());
        held.setImageBitmap(picture);
        held.setScaleType(ImageView.ScaleType.FIT_XY);
        LayoutParams lp = new LayoutParams(anchor.width(), anchor.height());
        lp.leftMargin = anchor.left;
        lp.topMargin = anchor.top;
        addView(held, lp);
        original.setVisibility(INVISIBLE); // the lit copy stands in for it
        if (placed) { // the card is already out: the picture that followed the finger was this big, so no new rise
            held.setScaleX(1.09f);
            held.setScaleY(1.09f);
        }
    }

    private static Bitmap snapshot(View v) {
        Bitmap b = Bitmap.createBitmap(Math.max(1, v.getWidth()), Math.max(1, v.getHeight()), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        return b;
    }

    void dismiss() { dismiss(true); }

    /** @param restore false when the held app is being carried off, so it must stay out of sight where it was */
    void dismiss(boolean restore) {
        if (gone) return;
        gone = true;
        this.restore = restore;
        if (closed != null) closed.run();
        if (entry != null) entry.cancel();
        if (lift != null) lift.cancel();
        card.animate().cancel();
        card.animate().alpha(0f).scaleX(.9f).scaleY(.9f).setDuration(130).setInterpolator(Motion.IN).start();
        scrim.animate().alpha(0f).setDuration(150).start();
        if (held != null) held.animate().scaleX(1f).scaleY(1f).setDuration(150).setInterpolator(Motion.OUT).start();
        postDelayed(this::finish, (long) (170 * Math.max(1f, Motion.speed(getContext()))));
    }

    private void finish() {
        if (original != null && restore) original.setVisibility(VISIBLE);
        ViewGroup p = (ViewGroup) getParent();
        if (p != null) p.removeView(this);
    }

    /** Puts the card where it fits: below the held app if there is room, otherwise above it. */
    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (placed || card.getHeight() == 0) return;
        placed = true;
        int w = getWidth(), h = getHeight(), cw = card.getWidth(), ch = card.getHeight(), edge = m.px(20), gap = m.px(12);
        float x = (w - cw) / 2f, y = (h - ch) / 2f;
        if (anchor != null) {
            x = Math.max(edge, Math.min(w - cw - edge, anchor.centerX() - cw / 2f));
            boolean room = anchor.bottom + gap + ch <= h - m.px(70);
            boolean roomAbove = anchor.top - gap - ch >= m.statusBar + edge;
            below = anchor.centerY() < h * .5f ? room || !roomAbove : !roomAbove;
            y = below ? anchor.bottom + gap : anchor.top - gap - ch;
            y = Math.max(m.statusBar + edge, Math.min(h - ch - edge, y));
            card.setPivotX(Math.max(0, Math.min(cw, anchor.centerX() - x)));
            card.setPivotY(below ? 0 : ch);
        } else {
            card.setPivotX(cw / 2f);
            card.setPivotY(ch / 2f);
        }
        card.setTranslationX(x);
        card.setTranslationY(y);
        Log.i("TitaniumNoir", "menu card at " + Math.round(x) + "," + Math.round(y) + " size " + cw + "x" + ch
                + (anchor == null ? " in the middle" : (below ? " below" : " above") + " the icon at " + anchor.toShortString())
                + " on a screen " + w + "x" + h);
        play();
    }

    /** The card pops out of the held app, its choices follow one by one, and the app itself lifts. */
    private void play() {
        if (gone) return;
        entry = Motion.pop(card, .5f, 320, 0, .72f);
        int n = card.getChildCount();
        for (int i = 0; i < n; i++) {
            View row = card.getChildAt(i);
            int order = below ? i : n - 1 - i;
            row.setAlpha(0f);
            row.setTranslationY(below ? -m.px(10) : m.px(10));
            row.animate().alpha(1f).translationY(0f).setStartDelay(50 + order * 30L).setDuration(240)
                    .setInterpolator(Motion.OUT).start();
        }
        if (held != null) lift();
    }

    /** The lit app rises a little. */
    private void lift() {
        if (held == null || gone) return;
        Interpolator spring = Motion.spring(.6f);
        lift = ValueAnimator.ofFloat(0f, 1f);
        lift.setDuration(340);
        lift.addUpdateListener(v -> {
            float k = 1f + .09f * spring.getInterpolation(v.getAnimatedFraction());
            held.setScaleX(k);
            held.setScaleY(k);
        });
        lift.start();
    }
}
