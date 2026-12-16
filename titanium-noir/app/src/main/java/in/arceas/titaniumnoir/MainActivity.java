package in.arceas.titaniumnoir;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public class MainActivity extends Activity {
    private static final int COLS = 5, ROWS = 6, PAGES = 3, DOCK = -1;

    private static final class App {
        String label, key;
        ComponentName name;
        Bitmap icon;
    }

    private final Map<String, App> apps = new LinkedHashMap<>();
    private final List<App> shown = new ArrayList<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private AppWidgetManager widgets;
    private AppWidgetHost host;
    private JSONArray items = new JSONArray();
    private Swipe screen;
    private LinearLayout home, drawerView;
    private FrameLayout pageView, dockView;
    private TextView dots;
    private EditText search;
    private GridView grid;
    private BaseAdapter adapter;
    private int page, pending = -1;
    private JSONObject moving;

    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { load(); }
    };
    private final BroadcastReceiver clock = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { draw(); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        if (b != null) pending = b.getInt("pending", -1);
        widgets = AppWidgetManager.getInstance(this);
        host = new AppWidgetHost(this, 1);

        screen = new Swipe(this, new Swipe.Listener() {
            public boolean wants(int dx, int dy) {
                if (drawerView.getVisibility() == View.VISIBLE) return dy > 0 && !grid.canScrollVertically(-1);
                return dx != 0 || dy < 0;
            }
            public void swiped(int dx, int dy) {
                if (dy != 0) { open(dy < 0); return; }
                page = Math.max(0, Math.min(PAGES - 1, page - dx));
                draw();
            }
        });
        screen.setFitsSystemWindows(true);

        home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        pageView = new FrameLayout(this);
        pageView.setOnLongClickListener(v -> { emptyMenu(); return true; });
        home.addView(pageView, new LinearLayout.LayoutParams(-1, 0, 1));
        dots = text("", 12);
        home.addView(dots, new LinearLayout.LayoutParams(-1, dp(28)));
        dockView = new FrameLayout(this);
        home.addView(dockView, new LinearLayout.LayoutParams(-1, dp(84)));
        screen.addView(home);
        buildDrawer();
        setContentView(screen);
        pageView.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> {
            if (r - l != or - ol || bt - t != ob - ot) ui.post(this::draw);
        });

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packages, f);
        IntentFilter t = new IntentFilter(Intent.ACTION_TIME_TICK);
        t.addAction(Intent.ACTION_TIME_CHANGED);
        t.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(clock, t);
        load();
    }

    @Override protected void onStart() { super.onStart(); host.startListening(); }
    @Override protected void onStop() { host.stopListening(); super.onStop(); }
    @Override protected void onResume() { super.onResume(); draw(); }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("pending", pending); }

    @Override protected void onDestroy() {
        unregisterReceiver(packages);
        unregisterReceiver(clock);
        worker.shutdown();
        super.onDestroy();
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (drawerView.getVisibility() != View.VISIBLE) page = 0;
        open(false);
        draw();
    }

    @Override public void onBackPressed() { moving = null; open(false); }

    // ---------- apps ----------

    private void load() {
        final int size = dp(56);
        worker.execute(() -> {
            PackageManager pm = getPackageManager();
            List<App> found = new ArrayList<>();
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo r : pm.queryIntentActivities(q, 0)) {
                if (r.activityInfo.packageName.equals(getPackageName())) continue;
                App a = new App();
                a.name = new ComponentName(r.activityInfo.packageName, r.activityInfo.name);
                a.key = a.name.flattenToString();
                a.label = r.loadLabel(pm).toString();
                a.icon = Titanium.render(r.loadIcon(pm), size);
                found.add(a);
            }
            Collections.sort(found, (x, y) -> x.label.compareToIgnoreCase(y.label));
            ui.post(() -> {
                apps.clear();
                for (App a : found) apps.put(a.key, a);
                restore();
                filter();
                draw();
            });
        });
    }

    private void launch(App a) {
        try {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(a.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("Could not open " + a.label);
        }
    }

    // ---------- saved layout ----------

    private static JSONObject item(String type, int page, int x, int y, int w, int h) {
        JSONObject o = new JSONObject();
        try { o.put("t", type).put("p", page).put("x", x).put("y", y).put("w", w).put("h", h); }
        catch (JSONException e) { throw new IllegalStateException(e); }
        return o;
    }

    private static void set(JSONObject o, String key, Object value) {
        try { o.put(key, value); } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    private void save() { prefs.edit().putString("layout", items.toString()).apply(); }

    private void restore() {
        try {
            String saved = prefs.getString("layout", null);
            if (saved != null) { items = new JSONArray(saved); return; }
        } catch (JSONException ignored) {}
        items = new JSONArray();
        items.put(item("clock", 0, 0, 0, 3, 2));
        items.put(item("search", 0, 0, 4, 5, 1));
        folder("Google", 0, 0, 5, "Google", "Gmail", "Maps", "YouTube", "Drive", "YT Music", "Google TV", "Photos", "Contacts");
        app(0, 1, 5, "Play Store");
        app(0, 2, 5, "Calendar");
        app(0, 3, 5, "Settings");
        folder("Tools", 0, 4, 5, "Clone Phone", "Clock", "Camera", "Calculator", "Compass");
        app(1, 3, 0, "Music");
        app(1, 4, 0, "My Files", "Files");
        app(1, 3, 1, "Videos");
        app(1, 4, 1, "WhatsApp");
        app(DOCK, 0, 0, "Phone");
        app(DOCK, 1, 0, "Chrome");
        app(DOCK, 2, 0, "Photos", "Gallery");
        app(DOCK, 3, 0, "Messages");
        app(DOCK, 4, 0, "Camera");
        save();
    }

    private App named(String... labels) {
        for (String l : labels)
            for (App a : apps.values()) if (a.label.equalsIgnoreCase(l)) return a;
        return null;
    }

    private void app(int p, int x, int y, String... labels) {
        App a = named(labels);
        if (a == null) return;
        JSONObject o = item("app", p, x, y, 1, 1);
        set(o, "key", a.key);
        items.put(o);
    }

    private void folder(String name, int p, int x, int y, String... labels) {
        JSONArray keys = new JSONArray();
        for (String l : labels) { App a = named(l); if (a != null) keys.put(a.key); }
        if (keys.length() == 0) return;
        JSONObject o = item("folder", p, x, y, 1, 1);
        set(o, "name", name);
        set(o, "keys", keys);
        items.put(o);
    }

    private JSONObject at(int p, int x, int y) {
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o.optInt("p") == p && x >= o.optInt("x") && x < o.optInt("x") + o.optInt("w")
                    && y >= o.optInt("y") && y < o.optInt("y") + o.optInt("h")) return o;
        }
        return null;
    }

    private boolean free(int p, int x, int y, int w, int h, JSONObject self) {
        if (x < 0 || y < 0 || x + w > COLS || y + h > (p == DOCK ? 1 : ROWS)) return false;
        for (int i = x; i < x + w; i++)
            for (int j = y; j < y + h; j++) {
                JSONObject o = at(p, i, j);
                if (o != null && o != self) return false;
            }
        return true;
    }

    private void delete(JSONObject o) {
        for (int i = 0; i < items.length(); i++)
            if (items.optJSONObject(i) == o) { items.remove(i); break; }
        if (o.optString("t").equals("widget")) host.deleteAppWidgetId(o.optInt("id"));
        save();
        draw();
    }

    // ---------- home ----------

    private void draw() {
        if (pageView == null || pageView.getWidth() == 0 || apps.isEmpty()) return;
        pageView.removeAllViews();
        dockView.removeAllViews();
        int cw = pageView.getWidth() / COLS, ch = pageView.getHeight() / ROWS;
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            int p = o.optInt("p");
            if (p != page && p != DOCK) continue;
            View v = view(o, cw);
            if (v == null) continue;
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(o.optInt("w") * cw, p == DOCK ? -1 : o.optInt("h") * ch);
            lp.leftMargin = o.optInt("x") * cw;
            lp.topMargin = p == DOCK ? 0 : o.optInt("y") * ch;
            (p == DOCK ? dockView : pageView).addView(v, lp);
        }
        if (moving != null) { targets(pageView, page, ROWS, cw, ch); targets(dockView, DOCK, 1, cw, dockView.getHeight()); }
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < PAGES; i++) s.append(i == page ? "●   " : "○   ");
        dots.setText(s.toString().trim());
    }

    /** While moving something, every cell is a place to drop it. */
    private void targets(FrameLayout into, int p, int rows, int cw, int ch) {
        for (int x = 0; x < COLS; x++)
            for (int y = 0; y < rows; y++) {
                View v = new View(this);
                GradientDrawable g = new GradientDrawable();
                g.setStroke(dp(1), 0x66D2DEED);
                g.setCornerRadius(dp(12));
                v.setBackground(new InsetDrawable(g, dp(4)));
                final int cx = x, cy = y;
                v.setOnClickListener(b -> drop(p, cx, cy));
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(cw, ch);
                lp.leftMargin = x * cw;
                lp.topMargin = y * ch;
                into.addView(v, lp);
            }
    }

    private void drop(int p, int x, int y) {
        JSONObject m = moving, there = at(p, x, y);
        moving = null;
        boolean app = m.optString("t").equals("app");
        if (there != null && there != m && app && there.optString("t").equals("app")) {
            set(there, "t", "folder");
            set(there, "name", "Folder");
            set(there, "keys", new JSONArray().put(there.optString("key")).put(m.optString("key")));
            delete(m);
        } else if (there != null && there != m && app && there.optString("t").equals("folder")) {
            there.optJSONArray("keys").put(m.optString("key"));
            delete(m);
        } else if (free(p, x, y, m.optInt("w"), m.optInt("h"), m)) {
            set(m, "p", p); set(m, "x", x); set(m, "y", y);
            save();
            draw();
        } else {
            toast("It does not fit there");
            draw();
        }
    }

    private View view(JSONObject o, int cw) {
        String t = o.optString("t");
        View v;
        if (t.equals("app")) {
            App a = apps.get(o.optString("key"));
            if (a == null) return null;
            v = tile(a.icon, o.optInt("p") == DOCK ? "" : a.label);
            v.setOnClickListener(b -> launch(a));
        } else if (t.equals("folder")) {
            v = tile(mosaic(o.optJSONArray("keys")), o.optString("name"));
            v.setOnClickListener(b -> openFolder(o));
        } else if (t.equals("clock")) {
            v = new DotClock(this);
            v.setOnClickListener(b -> {
                try { startActivity(new Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)); }
                catch (ActivityNotFoundException | SecurityException e) { toast("No clock app found"); }
            });
        } else if (t.equals("search")) {
            TextView s = text("   Search", 15);
            s.setGravity(Gravity.CENTER_VERTICAL);
            s.setPadding(dp(18), 0, 0, 0);
            FrameLayout f = new FrameLayout(this);
            s.setBackground(pill());
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, dp(52), Gravity.CENTER);
            lp.leftMargin = lp.rightMargin = dp(14);
            f.addView(s, lp);
            s.setOnClickListener(b -> {
                try { startActivity(new Intent("android.search.action.GLOBAL_SEARCH").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                catch (ActivityNotFoundException | SecurityException e) { open(true); }
            });
            s.setOnLongClickListener(b -> { itemMenu(o); return true; });
            return f;
        } else {
            AppWidgetProviderInfo info = widgets.getAppWidgetInfo(o.optInt("id"));
            if (info == null) return null;
            AppWidgetHostView w = host.createView(this, o.optInt("id"), info);
            float d = getResources().getDisplayMetrics().density;
            int wide = Math.round(o.optInt("w") * cw / d), tall = Math.round(o.optInt("h") * pageView.getHeight() / ROWS / d);
            w.updateAppWidgetSize(null, wide, tall, wide, tall);
            return w; // widgets keep their own touches; move or remove them from the empty-space menu
        }
        v.setOnLongClickListener(b -> { itemMenu(o); return true; });
        return v;
    }

    private TextView tile(Bitmap icon, String label) {
        TextView t = text(label, 12);
        BitmapDrawable d = new BitmapDrawable(getResources(), icon);
        d.setBounds(0, 0, dp(56), dp(56));
        t.setCompoundDrawables(null, d, null, null);
        t.setCompoundDrawablePadding(dp(6));
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private TextView text(String s, int sp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(0xFFEFF4FB);
        t.setShadowLayer(4, 0, 1, 0xFF000000);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private Drawable pill() {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xE6232B36, 0xE60B1020});
        g.setCornerRadius(dp(28));
        g.setStroke(dp(1), 0x664E627B);
        return g;
    }

    private Bitmap mosaic(JSONArray keys) {
        int s = dp(56), cell = s / 4;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setColor(0xB3131922);
        c.drawRoundRect(0, 0, s, s, s * .22f, s * .22f, p);
        p.setColor(0xFFFFFFFF);
        for (int i = 0, n = 0; i < keys.length() && n < 9; i++) {
            App a = apps.get(keys.optString(i));
            if (a == null) continue;
            int x = s / 16 + (n % 3) * (cell + s / 16), y = s / 16 + (n / 3) * (cell + s / 16);
            c.drawBitmap(a.icon, null, new Rect(x, y, x + cell, y + cell), p);
            n++;
        }
        return b;
    }

    private void openFolder(JSONObject o) {
        JSONArray keys = o.optJSONArray("keys");
        GridLayout g = new GridLayout(this);
        g.setColumnCount(3);
        g.setPadding(dp(8), dp(16), dp(8), dp(16));
        AlertDialog d = new AlertDialog.Builder(this).setTitle(o.optString("name")).setView(g).create();
        for (int i = 0; i < keys.length(); i++) {
            App a = apps.get(keys.optString(i));
            if (a == null) continue;
            final int index = i;
            TextView t = tile(a.icon, a.label);
            t.setOnClickListener(v -> { d.dismiss(); launch(a); });
            t.setOnLongClickListener(v -> {
                keys.remove(index);
                if (keys.length() == 0) delete(o); else { save(); draw(); }
                d.dismiss();
                toast(a.label + " removed from folder");
                return true;
            });
            g.addView(t, new ViewGroup.LayoutParams(dp(88), dp(96)));
        }
        d.show();
    }

    private void itemMenu(JSONObject o) {
        boolean folder = o.optString("t").equals("folder");
        String[] choices = folder ? new String[]{"Move", "Remove", "Rename"} : new String[]{"Move", "Remove"};
        new AlertDialog.Builder(this).setItems(choices, (d, i) -> {
            if (i == 0) { moving = o; draw(); toast("Swipe to a page, then tap a space"); }
            else if (i == 1) delete(o);
            else {
                EditText e = new EditText(this);
                e.setText(o.optString("name"));
                new AlertDialog.Builder(this).setView(e).setPositiveButton("Save", (a, b) -> {
                    set(o, "name", e.getText().toString());
                    save();
                    draw();
                }).show();
            }
        }).show();
    }

    private void emptyMenu() {
        List<String> names = new ArrayList<>(Arrays.asList("Add a widget", "Set as home app"));
        List<Runnable> actions = new ArrayList<>(Arrays.asList(this::pick,
                () -> startActivity(new Intent(Settings.ACTION_HOME_SETTINGS))));
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o.optInt("p") != page || !o.optString("t").equals("widget")) continue;
            AppWidgetProviderInfo info = widgets.getAppWidgetInfo(o.optInt("id"));
            String n = info == null ? "widget" : info.loadLabel(getPackageManager());
            names.add("Move " + n);
            actions.add(() -> { moving = o; draw(); });
            names.add("Resize " + n);
            actions.add(() -> resize(o));
            names.add("Remove " + n);
            actions.add(() -> delete(o));
        }
        new AlertDialog.Builder(this).setItems(names.toArray(new String[0]), (d, i) -> actions.get(i).run()).show();
    }

    private void resize(JSONObject o) {
        List<int[]> sizes = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (int w = 1; w <= COLS; w++)
            for (int h = 1; h <= 4; h++)
                if (free(o.optInt("p"), o.optInt("x"), o.optInt("y"), w, h, o)) {
                    sizes.add(new int[]{w, h});
                    names.add(w + " wide, " + h + " tall");
                }
        new AlertDialog.Builder(this).setItems(names.toArray(new String[0]), (d, i) -> {
            set(o, "w", sizes.get(i)[0]);
            set(o, "h", sizes.get(i)[1]);
            save();
            draw();
        }).show();
    }

    // ---------- widgets ----------

    private void pick() {
        PackageManager pm = getPackageManager();
        List<AppWidgetProviderInfo> list = new ArrayList<>(widgets.getInstalledProviders());
        Map<AppWidgetProviderInfo, String> names = new HashMap<>();
        for (AppWidgetProviderInfo p : list) {
            String app = p.provider.getPackageName();
            try { app = pm.getApplicationLabel(pm.getApplicationInfo(app, 0)).toString(); }
            catch (PackageManager.NameNotFoundException ignored) {}
            names.put(p, app + ": " + p.loadLabel(pm));
        }
        Collections.sort(list, (x, y) -> names.get(x).compareToIgnoreCase(names.get(y)));
        String[] labels = new String[list.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = names.get(list.get(i));
        new AlertDialog.Builder(this).setTitle("Add a widget").setItems(labels, (d, i) -> {
            ComponentName provider = list.get(i).provider;
            pending = host.allocateAppWidgetId();
            if (widgets.bindAppWidgetIdIfAllowed(pending, provider)) configure();
            else startActivityForResult(new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pending)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider), 1);
        }).show();
    }

    private void configure() {
        AppWidgetProviderInfo info = widgets.getAppWidgetInfo(pending);
        boolean optional = Build.VERSION.SDK_INT >= 28 && info != null
                && (info.widgetFeatures & AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0;
        if (info != null && info.configure != null && !optional) {
            try { host.startAppWidgetConfigureActivityForResult(this, pending, 0, 2, null); return; }
            catch (ActivityNotFoundException | SecurityException ignored) {}
        }
        keep();
    }

    /** Puts the new widget in the first space big enough, starting with the page on screen. */
    private void keep() {
        AppWidgetProviderInfo info = pending < 0 ? null : widgets.getAppWidgetInfo(pending);
        if (info == null) return;
        int cw = Math.max(1, pageView.getWidth() / COLS), ch = Math.max(1, pageView.getHeight() / ROWS);
        int w = Math.max(2, Math.min(COLS, (info.minWidth + cw - 1) / cw));
        int h = Math.max(1, Math.min(4, (info.minHeight + ch - 1) / ch));
        for (int n = 0; n < PAGES; n++) {
            int p = (page + n) % PAGES;
            for (int y = 0; y < ROWS; y++)
                for (int x = 0; x < COLS; x++)
                    if (free(p, x, y, w, h, null)) {
                        JSONObject o = item("widget", p, x, y, w, h);
                        set(o, "id", pending);
                        items.put(o);
                        pending = -1;
                        page = p;
                        save();
                        draw();
                        return;
                    }
        }
        host.deleteAppWidgetId(pending);
        pending = -1;
        toast("No room: remove something first");
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 1 && request != 2) return;
        if (result != RESULT_OK) { if (pending >= 0) host.deleteAppWidgetId(pending); pending = -1; }
        else if (request == 1) configure();
        else keep();
    }

    // ---------- app drawer ----------

    private void buildDrawer() {
        drawerView = new LinearLayout(this);
        drawerView.setOrientation(LinearLayout.VERTICAL);
        drawerView.setBackgroundColor(0xE605060D);
        drawerView.setPadding(dp(8), dp(12), dp(4), 0);
        drawerView.setClickable(true);

        search = new EditText(this);
        search.setHint("Enter an app name");
        search.setSingleLine();
        search.setTextSize(15);
        search.setBackground(pill());
        search.setPadding(dp(20), 0, dp(20), 0);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int c, int d) {}
            public void afterTextChanged(Editable s) { filter(); }
        });
        drawerView.addView(search, new LinearLayout.LayoutParams(-1, dp(48)));
        TextView title = text("All apps", 13);
        title.setGravity(Gravity.START);
        title.setTextColor(0xFF8B9BAF);
        title.setPadding(dp(14), dp(18), 0, dp(10));
        drawerView.addView(title);

        LinearLayout body = new LinearLayout(this);
        grid = new GridView(this);
        grid.setNumColumns(COLS);
        grid.setVerticalSpacing(dp(22));
        grid.setVerticalScrollBarEnabled(false);
        adapter = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int i) { return shown.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View v, ViewGroup parent) {
                TextView t = tile(shown.get(i).icon, shown.get(i).label);
                t.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
                return t;
            }
        };
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, i, id) -> launch(shown.get(i)));
        grid.setOnItemLongClickListener((p, v, i, id) -> { drawerMenu(shown.get(i)); return true; });
        body.addView(grid, new LinearLayout.LayoutParams(0, -1, 1));

        String letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ#";
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.VERTICAL);
        for (char ch : letters.toCharArray()) {
            TextView t = text(String.valueOf(ch), 10);
            t.setTextColor(0xFF8B9BAF);
            strip.addView(t, new LinearLayout.LayoutParams(-1, 0, 1));
        }
        strip.setOnTouchListener((v, e) -> {
            v.getParent().requestDisallowInterceptTouchEvent(true);
            int i = Math.max(0, Math.min(26, (int) (e.getY() / v.getHeight() * 27)));
            for (int k = 0; k < shown.size(); k++) {
                char first = Character.toUpperCase(shown.get(k).label.charAt(0));
                if (i == 26 ? !Character.isLetter(first) : first == letters.charAt(i)) { grid.setSelection(k); break; }
            }
            return true;
        });
        body.addView(strip, new LinearLayout.LayoutParams(dp(20), -1));
        drawerView.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        drawerView.setVisibility(View.GONE);
        screen.addView(drawerView);
    }

    private void open(boolean drawer) {
        drawerView.setVisibility(drawer ? View.VISIBLE : View.GONE);
        home.setVisibility(drawer ? View.INVISIBLE : View.VISIBLE);
        search.setText("");
        grid.setSelection(0);
        if (!drawer) getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    private void filter() {
        String q = search.getText().toString().toLowerCase(Locale.ROOT).trim();
        shown.clear();
        for (App a : apps.values()) if (a.label.toLowerCase(Locale.ROOT).contains(q)) shown.add(a);
        adapter.notifyDataSetChanged();
    }

    private void drawerMenu(App a) {
        new AlertDialog.Builder(this).setTitle(a.label).setItems(new String[]{"Add to home", "App info"}, (d, i) -> {
            if (i == 1) {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + a.name.getPackageName())));
                return;
            }
            for (int n = 0; n < PAGES; n++) {
                int p = (page + n) % PAGES;
                for (int y = ROWS - 1; y >= 0; y--)
                    for (int x = 0; x < COLS; x++)
                        if (free(p, x, y, 1, 1, null)) {
                            JSONObject o = item("app", p, x, y, 1, 1);
                            set(o, "key", a.key);
                            items.put(o);
                            page = p;
                            save();
                            open(false);
                            draw();
                            return;
                        }
            }
            toast("Home is full");
        }).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
