package in.arceas.titaniumnoir;

/**
 * Where things go on the home screen. The numbers were measured on the Realme home screen
 * (720 px wide) and are scaled to whatever screen this runs on.
 */
final class Metrics {
    static final int COLS = 5, ROWS = 6, PAGES = 3, DOCK = -1;

    /** One unit is 1/720 of the screen width. */
    final float u;
    final int w, h;
    /** The home grid: cell size and where it starts. */
    final int cellW, cellH, left, top;
    /** App icon, gap above it, name size, gap between icon and name, space round a widget. */
    final int icon, iconTop, text, gap, pad;
    final int dockTop, dotsY;
    final int statusBar;

    Metrics(int w, int h, int statusBar, int navigationBar) {
        this.w = w;
        this.h = h;
        this.statusBar = statusBar;
        u = w / 720f;
        icon = px(106);
        iconTop = px(17);
        text = px(16);
        gap = px(28);
        pad = px(10);
        cellW = px(136);
        left = (w - COLS * cellW) / 2;
        int dockBottom = h - Math.max(px(60), navigationBar + px(12));
        dockTop = dockBottom - icon;
        dotsY = dockTop - px(113);
        top = Math.max(px(120), statusBar + px(56));
        cellH = (dotsY - px(67) - top) / ROWS;
    }

    int px(float units) { return Math.round(units * u); }

    int cellLeft(int x) { return left + x * cellW; }

    int cellTop(int y) { return top + y * cellH; }
}
