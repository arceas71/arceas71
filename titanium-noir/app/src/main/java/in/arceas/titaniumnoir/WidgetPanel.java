package in.arceas.titaniumnoir;

import android.animation.ValueAnimator;
import android.appwidget.AppWidgetProviderInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The widget picker, the usual way: a panel that rises from the bottom, with every app that has widgets and
 * a picture of each one. Tapping a widget puts it on the page that is showing.
 */
final class WidgetPanel extends FrameLayout {
    private final MainActivity a;
    private final Metrics m;
    private final Runnable closed;
    private final View scrim;
    private final LinearLayout panel;
    private final int height;
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private ValueAnimator motion;
    private boolean gone;

    WidgetPanel(MainActivity a, Metrics m, List<Pick.Group> groups, Runnable closed) {
        super(a);
        this.a = a;
        this.m = m;
        this.closed = closed;
        height = Math.round(m.h * .68f);
        setClickable(true);
        setOnClickListener(v -> dismiss());

        scrim = new View(a);
        scrim.setBackgroundColor(0xB0000000);
        addView(scrim, new LayoutParams(-1, -1));

        panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFA2A3340, 0xFA111823, 0xFA070A12});
        float r = m.px(38);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        g.setStroke(Math.max(1, m.px(1.5f)), 0x884E627B);
        panel.setBackground(g);
        addView(panel, new LayoutParams(-1, height, Gravity.BOTTOM));

        View handle = new View(a);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0x66D2DEED);
        pill.setCornerRadius(m.px(4));
        handle.setBackground(pill);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(m.px(64), m.px(6));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.topMargin = m.px(16);
        panel.addView(handle, hp);

        TextView title = text("Widgets", 27, 0xFFF2F6FC, true);
        title.setPadding(m.px(30), m.px(18), m.px(30), 0);
        panel.addView(title);
        TextView hint = text("Tap a widget to add it to this page", 16, 0xFF8B9BAF, false);
        hint.setPadding(m.px(30), m.px(4), m.px(30), m.px(10));
        panel.addView(hint);

        ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, 0, 0, m.px(40));
        scroll.addView(list, new ViewGroup.LayoutParams(-1, -2));
        for (Pick.Group group : groups) list.addView(group(group));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private TextView text(String s, float size, int colour, boolean bold) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px(size));
        t.setTextColor(colour);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    /** One app: its name above a row of its widgets. */
    private View group(Pick.Group group) {
        LinearLayout block = new LinearLayout(getContext());
        block.setOrientation(LinearLayout.VERTICAL);
        block.setPadding(0, m.px(16), 0, m.px(6));

        LinearLayout head = new LinearLayout(getContext());
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(m.px(30), 0, m.px(30), m.px(10));
        ImageView icon = new ImageView(getContext());
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Bitmap ours = a.iconOf(group.pkg);
        if (ours != null) {
            icon.setImageBitmap(ours);
        } else {
            try {
                icon.setImageDrawable(a.getPackageManager().getApplicationIcon(group.pkg));
            } catch (PackageManager.NameNotFoundException ignored) {
                // no picture then, the name is enough
            }
        }
        head.addView(icon, new LinearLayout.LayoutParams(m.px(42), m.px(42)));
        TextView name = text(group.app, 20, 0xFFEEF3FA, true);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1);
        np.leftMargin = m.px(16);
        head.addView(name, np);
        int n = group.options.size();
        head.addView(text(n == 1 ? "1 widget" : n + " widgets", 15, 0xFF8B9BAF, false));
        block.addView(head);

        HorizontalScrollView row = new HorizontalScrollView(getContext());
        row.setHorizontalScrollBarEnabled(false);
        row.setOverScrollMode(OVER_SCROLL_NEVER);
        LinearLayout cards = new LinearLayout(getContext());
        cards.setPadding(m.px(24), 0, m.px(24), 0);
        for (Pick.Option o : group.options) cards.addView(card(o, ours));
        row.addView(cards, new ViewGroup.LayoutParams(-2, -2));
        block.addView(row);
        return block;
    }

    /** One widget: a picture of it, its name and how many cells it takes. */
    private View card(Pick.Option o, Bitmap fallback) {
        AppWidgetProviderInfo info = (AppWidgetProviderInfo) o.handle;
        int[] cells = a.widgets.cells(info);
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(m.px(6), 0, m.px(6), 0);

        FrameLayout frame = new FrameLayout(getContext());
        GradientDrawable well = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0x55222B38, 0x55090D16});
        well.setCornerRadius(m.px(24));
        well.setStroke(Math.max(1, m.px(1.2f)), 0x664E627B);
        frame.setBackground(well);
        ImageView picture = new ImageView(getContext());
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        picture.setPadding(m.px(12), m.px(12), m.px(12), m.px(12));
        if (fallback != null) picture.setImageBitmap(fallback);
        frame.addView(picture, new FrameLayout.LayoutParams(-1, -1));
        card.addView(frame, new LinearLayout.LayoutParams(m.px(212), m.px(152)));
        try {
            loader.execute(() -> {
                Drawable d = null;
                try {
                    d = info.loadPreviewImage(a, 0);
                    if (d == null) d = info.loadIcon(a, 0);
                } catch (RuntimeException ignored) {
                    // the picture is only for show
                }
                Drawable shown = d;
                if (shown != null) picture.post(() -> picture.setImageDrawable(shown));
            });
        } catch (RuntimeException closing) {
            // the panel is already gone
        }

        TextView label = text(o.label, 16, 0xFFEEF3FA, false);
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(m.px(6), m.px(10), m.px(6), 0);
        card.addView(label, new LinearLayout.LayoutParams(m.px(212), -2));
        TextView size = text(cells[0] + " \u00D7 " + cells[1], 14, 0xFF8B9BAF, false);
        size.setPadding(m.px(6), m.px(2), m.px(6), m.px(4));
        card.addView(size);

        card.setOnClickListener(v -> {
            dismiss();
            a.widgets.add(info.provider, new Pick.Want("", a.home.page(), -1, -1, cells[0], cells[1]), false);
        });
        card.setOnTouchListener((v, e) -> {
            int action = e.getActionMasked();
            v.setAlpha(action == android.view.MotionEvent.ACTION_DOWN || action == android.view.MotionEvent.ACTION_MOVE ? .7f : 1f);
            return false;
        });
        return card;
    }

    // ------------------------------------------------------------------ coming and going

    void show(ViewGroup parent) {
        parent.addView(this, new LayoutParams(-1, -1));
        scrim.setAlpha(0f);
        panel.setTranslationY(height);
        Interpolator spring = Motion.spring(.9f);
        motion = ValueAnimator.ofFloat(0f, 1f);
        motion.setDuration(420);
        motion.addUpdateListener(v -> {
            float t = v.getAnimatedFraction();
            panel.setTranslationY(height * (1f - spring.getInterpolation(t)));
            scrim.setAlpha(Math.min(1f, t * 2.5f));
        });
        motion.start();
    }

    void dismiss() {
        if (gone) return;
        gone = true;
        loader.shutdownNow();
        if (motion != null) motion.cancel();
        if (closed != null) closed.run();
        float from = panel.getTranslationY();
        motion = ValueAnimator.ofFloat(0f, 1f);
        motion.setDuration(240);
        motion.setInterpolator(Motion.IN);
        motion.addUpdateListener(v -> {
            float t = v.getAnimatedFraction();
            panel.setTranslationY(from + (height - from) * t);
            scrim.setAlpha(1f - t);
        });
        motion.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                ViewGroup p = (ViewGroup) getParent();
                if (p != null) p.removeView(WidgetPanel.this);
            }
        });
        motion.start();
    }
}
