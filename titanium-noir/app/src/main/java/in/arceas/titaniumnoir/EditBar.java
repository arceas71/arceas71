package in.arceas.titaniumnoir;

import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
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
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x14000000, 0x30000000, 0xA0000000}));
        addView(shade, new LayoutParams(-1, -1));

        int top = m.dockTop - m.px(34);
        height = m.h - top;
        bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setClickable(true);
        bar.setPadding(m.px(18), m.px(26), m.px(18), 0);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xF22A3340, 0xF20B1020});
        float r = m.px(34);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        g.setStroke(Math.max(1, m.px(1.5f)), 0x884E627B);
        bar.setBackground(g);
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
        Glyph icon = new Glyph(c, glyph, 0xFFD2DEED);
        icon.setPadding(m.px(18), m.px(18), m.px(18), m.px(18));
        GradientDrawable well = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0x40596B83, 0x28232B36});
        well.setCornerRadius(m.px(26));
        well.setStroke(Math.max(1, m.px(1.2f)), 0x554E627B);
        icon.setBackground(well);
        t.addView(icon, new LinearLayout.LayoutParams(m.px(84), m.px(84)));
        TextView label = new TextView(c);
        label.setText(name);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px(18));
        label.setTextColor(0xFFC9D3E2);
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = m.px(10);
        t.addView(label, lp);
        StateListDrawable press = new StateListDrawable();
        GradientDrawable on = new GradientDrawable();
        on.setColor(0x26D2DEED);
        on.setCornerRadius(m.px(22));
        press.addState(new int[]{android.R.attr.state_pressed}, on);
        press.addState(new int[]{}, new ColorDrawable(0));
        t.setBackground(press);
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
