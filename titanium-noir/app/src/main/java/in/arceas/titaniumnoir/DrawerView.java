package in.arceas.titaniumnoir;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Every app in a grid, with a search box on top and the A to Z strip down the side. */
final class DrawerView extends FrameLayout {
    interface Listener {
        void launch(Icons.App app, View from);

        void hold(Icons.App app, Tile tile);

        void settings();
    }

    private static final String LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ#";

    private final Metrics m;
    private final Listener listener;
    private final EditText search;
    private final GridView grid;
    private final TextView bubble;
    private final BaseAdapter adapter;
    private final List<Icons.App> all = new ArrayList<>(), shown = new ArrayList<>();
    /** The parts that are not the grid: they come in first when the drawer opens. */
    private final List<View> head = new ArrayList<>();
    private final View strip;
    private final Runnable settled = () -> revealing = false;
    private ViewTreeObserver.OnPreDrawListener waiting;
    /** True while the icons are still rising into place, so the grid leaves their positions alone. */
    private boolean revealing;
    private int[] jump = new int[27];

    DrawerView(Context c, Metrics m, Listener listener) {
        super(c);
        this.m = m;
        this.listener = listener;
        setBackgroundColor(0x8007090F);
        setClickable(true);

        int top = Math.max(m.px(74), m.statusBar + m.px(12));

        search = new EditText(c);
        search.setHint("Enter an app name");
        search.setSingleLine();
        search.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px(21));
        search.setTextColor(0xFFEEF3FA);
        search.setHintTextColor(0xFF9AA6B8);
        search.setImeOptions(EditorInfo.IME_ACTION_GO);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        GradientDrawable pill = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xCC232B36, 0xCC0B1020});
        pill.setCornerRadius(m.px(34));
        pill.setStroke(Math.max(1, m.px(1.5f)), 0x664E627B);
        search.setBackground(pill);
        search.setPadding(m.px(78), 0, m.px(24), 0);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) { }

            @Override public void onTextChanged(CharSequence s, int a, int b, int d) { }

            @Override public void afterTextChanged(Editable s) {
                filter();
                grid.setSelection(0);
            }
        });
        search.setOnEditorActionListener((v, action, event) -> {
            if (!shown.isEmpty()) listener.launch(shown.get(0), null);
            return true;
        });
        LayoutParams sp = new LayoutParams(m.px(572), m.px(68));
        sp.leftMargin = m.px(40);
        sp.topMargin = top;
        addView(search, sp);
        head.add(search);

        Glyph magnifier = new Glyph(c, Glyph.SEARCH, 0xFFB8C4D6);
        LayoutParams mp = new LayoutParams(m.px(40), m.px(40));
        mp.leftMargin = m.px(60);
        mp.topMargin = top + m.px(14);
        addView(magnifier, mp);
        head.add(magnifier);

        Glyph gear = new Glyph(c, Glyph.GEAR, 0xFFD2DEED);
        gear.setPadding(m.px(14), m.px(14), m.px(14), m.px(14));
        gear.setOnClickListener(v -> {
            hideKeyboard();
            listener.settings();
        });
        LayoutParams gp = new LayoutParams(m.px(76), m.px(76));
        gp.leftMargin = m.px(620);
        gp.topMargin = top - m.px(4);
        addView(gear, gp);
        head.add(gear);

        TextView title = new TextView(c);
        title.setText("All apps");
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px(20));
        title.setTextColor(0xFFB4BCC8);
        LayoutParams tp = new LayoutParams(-2, -2);
        tp.leftMargin = m.px(46);
        tp.topMargin = top + m.px(120);
        addView(title, tp);
        head.add(title);

        grid = new GridView(c);
        grid.setNumColumns(5);
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setVerticalScrollBarEnabled(false);
        grid.setOverScrollMode(OVER_SCROLL_NEVER);
        grid.setSelector(android.R.color.transparent);
        grid.setClipToPadding(false);
        grid.setPadding(0, 0, 0, m.px(140));
        adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }

            @Override public Object getItem(int i) { return shown.get(i); }

            @Override public long getItemId(int i) { return i; }

            @Override public View getView(int i, View old, android.view.ViewGroup parent) {
                Tile t = old instanceof Tile ? (Tile) old : new Tile(getContext());
                t.setLayoutParams(new AbsListView.LayoutParams(-1, m.px(166)));
                Icons.App app = shown.get(i);
                t.show(app, null, app.label, m.px(84), m.px(24), m.px(16), m.px(26));
                // A tile that was recycled in the middle of the arrival would otherwise stay small and faint.
                if (!revealing && (t.getAlpha() != 1f || t.getTranslationY() != 0f || t.getScaleX() != 1f)) Motion.calm(t);
                return t;
            }
        };
        grid.setAdapter(adapter);
        grid.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int state) {
                if (state != SCROLL_STATE_IDLE) hideKeyboard();
            }

            @Override public void onScroll(AbsListView view, int first, int visible, int total) { }
        });
        grid.setOnItemClickListener((p, v, i, id) -> {
            hideKeyboard();
            listener.launch(shown.get(i), v);
        });
        grid.setOnItemLongClickListener((p, v, i, id) -> {
            hideKeyboard(); // the menu that follows would otherwise open behind the keyboard
            if (v instanceof Tile) listener.hold(shown.get(i), (Tile) v);
            return true;
        });
        LayoutParams gridp = new LayoutParams(m.px(655), -1);
        gridp.leftMargin = m.px(27);
        gridp.topMargin = top + m.px(166);
        addView(grid, gridp);

        bubble = new TextView(c);
        bubble.setTextSize(TypedValue.COMPLEX_UNIT_PX, m.px(46));
        bubble.setTextColor(0xFFFFFFFF);
        bubble.setGravity(Gravity.CENTER);
        bubble.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        GradientDrawable b = new GradientDrawable();
        b.setColor(0xE6232B36);
        b.setCornerRadius(m.px(26));
        b.setStroke(Math.max(1, m.px(1.5f)), 0x884E627B);
        bubble.setBackground(b);
        bubble.setVisibility(GONE);
        LayoutParams bp = new LayoutParams(m.px(104), m.px(104), Gravity.CENTER);
        addView(bubble, bp);

        strip = new Strip(c);
        LayoutParams stp = new LayoutParams(m.px(38), m.px(26 * 27), Gravity.END | Gravity.TOP);
        stp.topMargin = Math.round(m.h * .495f - m.px(13 * 27));
        addView(strip, stp);
    }

    void setApps(List<Icons.App> apps) {
        all.clear();
        all.addAll(apps);
        filter();
    }

    /** Redraws the icons, as more of them become ready. */
    void refresh() { grid.invalidateViews(); }

    /** Back to a clean search box and the top of the list. */
    void reset() {
        stopReveal();
        search.setText("");
        search.clearFocus();
        grid.setSelection(0);
        hideKeyboard();
    }

    private void stopReveal() {
        if (waiting != null) {
            getViewTreeObserver().removeOnPreDrawListener(waiting);
            waiting = null;
        }
        removeCallbacks(settled);
        revealing = false;
        for (View v : head) Motion.calm(v);
        Motion.calm(strip);
        for (int i = 0; i < grid.getChildCount(); i++) Motion.calm(grid.getChildAt(i));
    }

    /**
     * The drawer has just started to open: the search box drops in and the icons rise into place, row by
     * row from the top left. It waits for the first layout, so the icons it moves are the ones on screen.
     */
    void reveal() {
        stopReveal();
        revealing = true;
        postDelayed(settled, 1200);
        waiting = new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                getViewTreeObserver().removeOnPreDrawListener(this);
                waiting = null;
                play();
                return true;
            }
        };
        getViewTreeObserver().addOnPreDrawListener(waiting);
    }

    private void play() {
        for (View v : head) Motion.rise(v, -m.px(26), .97f, 0, 380);
        Motion.rise(strip, 0, 1f, 200, 360);
        int columns = Math.max(1, grid.getNumColumns());
        for (int i = 0; i < grid.getChildCount(); i++) {
            int row = i / columns, column = i % columns;
            Motion.rise(grid.getChildAt(i), m.px(54), .84f, 50 + row * 40L + column * 16L, 440);
        }
    }

    private void hideKeyboard() {
        getContext().getSystemService(InputMethodManager.class).hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    boolean atTop() { return !grid.canScrollVertically(-1); }

    boolean onStrip(float x) { return x > getWidth() - m.px(64); }

    private void filter() {
        String q = search.getText().toString().toLowerCase(Locale.ROOT).trim();
        shown.clear();
        if (q.isEmpty()) {
            shown.addAll(all);
        } else {
            for (Icons.App a : all) if (a.label.toLowerCase(Locale.ROOT).startsWith(q)) shown.add(a);
            for (Icons.App a : all) {
                String l = a.label.toLowerCase(Locale.ROOT);
                if (!l.startsWith(q) && l.contains(q)) shown.add(a);
            }
        }
        jump = new int[27];
        java.util.Arrays.fill(jump, -1);
        for (int i = 0; i < shown.size(); i++) {
            int k = letter(shown.get(i).label);
            if (jump[k] < 0) jump[k] = i;
        }
        int next = Math.max(0, shown.size() - 1);
        for (int k = 26; k >= 0; k--) {
            if (jump[k] < 0) jump[k] = next;
            else next = jump[k];
        }
        adapter.notifyDataSetChanged();
    }

    private static int letter(String label) {
        char c = label.isEmpty() ? '#' : Character.toUpperCase(label.charAt(0));
        return c >= 'A' && c <= 'Z' ? c - 'A' : 26;
    }

    /** The column of letters. Touch and slide to jump through the list. */
    private final class Strip extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int active = -1;

        Strip(Context c) {
            super(c);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(m.px(17));
            paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }

        @Override protected void onDraw(Canvas c) {
            float pitch = getHeight() / 27f;
            for (int i = 0; i < 27; i++) {
                paint.setColor(i == active ? 0xFFFFFFFF : 0xFFB0B9C6);
                c.drawText(String.valueOf(LETTERS.charAt(i)), getWidth() / 2f, (i + .5f) * pitch + paint.getTextSize() * .35f, paint);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                getParent().requestDisallowInterceptTouchEvent(true);
                int i = Math.max(0, Math.min(26, (int) (e.getY() / (getHeight() / 27f))));
                if (i != active) {
                    active = i;
                    grid.setSelection(jump[i]);
                    bubble.setText(String.valueOf(LETTERS.charAt(i)));
                    bubble.setVisibility(VISIBLE);
                    invalidate();
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                active = -1;
                bubble.setVisibility(GONE);
                invalidate();
            }
            return true;
        }
    }
}
