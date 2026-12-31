package in.arceas.titaniumnoir;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * What the home screen shows after a long press on an empty spot: the bottom row gives way to four tools.
 * It does not take touches itself, apart from the buttons, so icons can still be held and carried.
 */
final class EditBar extends FrameLayout {
    interface Tools {
        void widgets();

        void wallpaper();

        void icons();

        void settings();
    }

    private final Metrics m;
    private final View shade;
    private final LinearLayout bar;
    private final int height;

    EditBar(Context c, Metrics m, Tools tools) {
        super(c);
        this.m = m;
        setVisibility(GONE);
        shade = new View(c);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{Ui.alpha(Ui.night, .08f), Ui.alpha(Ui.night, .30f), Ui.alpha(Ui.night, .78f)}));
        addView(shade, new LayoutParams(-1, -1));

        int top = m.dockTop - m.px(34);
        height = m.h - top;
        bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setClickable(true);
        bar.setPadding(m.px(18), m.px(26), m.px(18), 0);
        bar.setBackground(Ui.glassTop(m.px(36)));
        bar.setElevation(m.px(16));
        bar.addView(tool(Glyph.WIDGET, "Widgets", tools::widgets), new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(tool(Glyph.IMAGE, "Wallpaper", tools::wallpaper), new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(tool(Glyph.SUN, "Icons", tools::icons), new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(tool(Glyph.GEAR, "Settings", tools::settings), new LinearLayout.LayoutParams(0, -2, 1));
        LayoutParams lp = new LayoutParams(-1, height, Gravity.BOTTOM);
        addView(bar, lp);
    }

    private View tool(int glyph, String name, Runnable action) {
        Context c = getContext();
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(0, m.px(4), 0, m.px(8));
        Glyph icon = new Glyph(c, glyph, Ui.accent);
        icon.setPadding(m.px(19), m.px(19), m.px(19), m.px(19));
        icon.setBackground(Ui.well(m, 28, true));
        t.addView(icon, new LinearLayout.LayoutParams(m.px(84), m.px(84)));
        TextView label = new TextView(c);
        label.setText(name);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px(18));
        label.setTextColor(Ui.soft);
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = m.px(10);
        t.addView(label, lp);
        t.setBackground(Ui.pressed(m, 24));
        t.setContentDescription(name);
        t.setOnClickListener(v -> action.run());
        return t;
    }

    /** @param k 0 with the bar away, 1 with it fully in place */
    void show(float k) {
        k = Math.max(0f, Math.min(1f, k));
        setVisibility(k > 0f ? VISIBLE : GONE);
        shade.setAlpha(k);
        bar.setTranslationY((1f - k) * (height + m.px(24)));
        bar.setAlpha(Math.min(1f, k * 2f));
    }
}
