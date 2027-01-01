package in.arceas.titaniumnoir;

import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import org.json.JSONObject;

/**
 * An open folder: a card in the middle of the screen with the folder's name on top and its apps in a grid.
 * It grows out of the folder's icon and shrinks back into it, the way the Realme home screen does it.
 */
final class FolderView extends FrameLayout {
    private static final Interpolator AWAY = new PathInterpolator(.3f, 0f, .8f, .15f);

    private final MainActivity a;
    private final Metrics m;
    private final JSONObject folder;
    private final Rect origin;
    private final Runnable closed;
    private final View scrim;
    private final LinearLayout card;
    private final TextView title;
    private final GridLayout grid;
    private ValueAnimator motion;
    private boolean placed, gone, iconHidden;
    /** Where the card rests, and how far it is from the icon it comes out of. */
    private float x, y, tx, ty, small, level;

    /**
     * @param origin where the folder's icon is, in this view's coordinates
     * @param closed called once when the folder starts to close
     */
    FolderView(MainActivity a, Metrics m, JSONObject folder, List<Icons.App> members, Rect origin, Runnable closed) {
        super(a);
        this.a = a;
        this.m = m;
        this.folder = folder;
        this.origin = origin;
        this.closed = closed;
        setClickable(true);
        setOnClickListener(v -> dismiss(false));

        scrim = new View(a);
        scrim.setBackgroundColor(Ui.alpha(Ui.night, .8f));
        addView(scrim, new LayoutParams(-1, -1));

        card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClickable(true);
        card.setBackground(Ui.glass(m.px(44)));
        card.setElevation(m.px(24));
        card.setPadding(m.px(18), m.px(4), m.px(18), m.px(22));

        title = new TextView(a);
        title.setText(folder.optString("name"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px(25));
        title.setTextColor(Ui.TEXT);
        title.setLetterSpacing(.02f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER);
        title.setSingleLine();
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPadding(m.px(20), m.px(26), m.px(20), m.px(18));
        title.setOnClickListener(v -> a.menus.rename(folder));
        card.addView(title, new LinearLayout.LayoutParams(-1, -2));

        grid = new GridLayout(a);
        grid.setColumnCount(3);
        GradientDrawable plate = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Ui.alpha(Ui.accent, .09f), Ui.alpha(Ui.accent, .03f)});
        plate.setCornerRadius(m.px(32));
        plate.setStroke(Math.max(1, m.px(1f)), Ui.alpha(Ui.accent, .14f));
        grid.setBackground(plate);
        for (Icons.App app : members) {
            Tile t = new Tile(a);
            t.show(app, null, app.label, m.px(90), m.px(14), m.px(16), m.px(26));
            t.setOnClickListener(v -> {
                dismiss(true);
                a.launch(app, v);
            });
            t.setOnLongClickListener(v -> {
                a.dnd.lift(folder, app, t);
                return true;
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = m.px(184);
            lp.height = m.px(160);
            grid.addView(t, lp);
        }
        if (members.size() > 9) {
            ScrollView scroll = new ScrollView(a);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setOverScrollMode(OVER_SCROLL_NEVER);
            scroll.addView(grid, new ViewGroup.LayoutParams(-1, -2));
            card.addView(scroll, new LinearLayout.LayoutParams(-1, m.px(160 * 3)));
        } else {
            card.addView(grid, new LinearLayout.LayoutParams(m.px(552), -2));
        }
        addView(card, new LayoutParams(m.px(588), -2));
    }

    /** The folder was renamed. */
    void retitle() { title.setText(folder.optString("name")); }

    // ------------------------------------------------------------------ opening

    void show(ViewGroup parent) {
        parent.addView(this, new LayoutParams(-1, -1));
        scrim.setAlpha(0f);
        card.setAlpha(0f);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (placed || card.getHeight() == 0 || gone) return;
        placed = true;
        int w = getWidth(), h = getHeight(), cw = card.getWidth(), ch = card.getHeight();
        x = (w - cw) / 2f;
        y = Math.max(m.statusBar + m.px(24), (h - ch) / 2f - m.px(46));
        small = Math.max(.1f, origin.width() / (float) cw);
        tx = origin.exactCenterX() - (x + cw / 2f);
        ty = origin.exactCenterY() - (y + ch / 2f);
        card.setPivotX(cw / 2f);
        card.setPivotY(ch / 2f);
        pose(0f);
        android.util.Log.i("TitaniumNoir", "folder card at " + Math.round(x) + "," + Math.round(y) + " size " + cw + "x" + ch
                + " on a screen " + w + "x" + h + ", growing out of " + origin.toShortString());
        Interpolator spring = Motion.spring(.8f);
        motion = ValueAnimator.ofFloat(0f, 1f);
        motion.setDuration(460);
        motion.addUpdateListener(v -> pose(spring.getInterpolation(v.getAnimatedFraction())));
        motion.start();
        title.setAlpha(0f);
        title.animate().alpha(1f).setStartDelay(110).setDuration(240).start();
        for (int i = 0; i < grid.getChildCount(); i++) Motion.rise(grid.getChildAt(i), m.px(18), .8f, 90 + i * 26L, 340);
    }

    /**
     * Puts the card between the icon it comes out of (0) and its place in the middle (1). A little past 1 it is
     * slightly too big, which is the small settle at the end of opening.
     */
    private void pose(float s) {
        level = s;
        float k = small + (1f - small) * s;
        card.setScaleX(k);
        card.setScaleY(k);
        card.setTranslationX(x + tx * (1f - s));
        card.setTranslationY(y + ty * (1f - s));
        card.setAlpha(Math.max(0f, Math.min(1f, s * 3.2f)));
        scrim.setAlpha(Math.max(0f, Math.min(1f, s * 1.5f)));
        hideIcon(s > .12f);
    }

    /** The folder's own icon on the home screen steps aside while the card is out of it. */
    private void hideIcon(boolean hide) {
        if (hide == iconHidden) return;
        iconHidden = hide;
        View icon = a.home.viewOf(folder);
        if (icon != null) icon.setVisibility(hide ? INVISIBLE : VISIBLE);
    }

    // ------------------------------------------------------------------ closing

    /** @param quick true when something is being opened or carried off: the card just fades instead of shrinking away */
    void dismiss(boolean quick) {
        if (gone) return;
        gone = true;
        if (motion != null) motion.cancel();
        if (closed != null) closed.run();
        if (quick || !placed) {
            card.animate().alpha(0f).scaleX(.96f).scaleY(.96f).setDuration(130).setInterpolator(Motion.IN).start();
            scrim.animate().alpha(0f).setDuration(150).start();
            postDelayed(this::finish, (long) (160 * Math.max(1f, Motion.speed(getContext()))));
            return;
        }
        float start = Math.max(.05f, level);
        motion = ValueAnimator.ofFloat(0f, 1f);
        motion.setDuration(290);
        motion.setInterpolator(AWAY);
        motion.addUpdateListener(v -> pose(start * (1f - v.getAnimatedFraction())));
        motion.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) { finish(); }
        });
        motion.start();
    }

    private void finish() {
        hideIcon(false);
        ViewGroup p = (ViewGroup) getParent();
        if (p != null) p.removeView(this);
    }
}
