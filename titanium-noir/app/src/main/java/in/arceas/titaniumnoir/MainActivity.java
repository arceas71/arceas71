package in.arceas.titaniumnoir;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private static final class App {
        String label, key;
        ComponentName name;
        Bitmap icon;
    }

    private final List<App> all = new ArrayList<>(), shown = new ArrayList<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private GridView grid;
    private EditText search;
    private Button toggle;
    private BaseAdapter adapter;
    private boolean drawer;
    private SharedPreferences prefs;
    private AppWidgetManager widgets;
    private AppWidgetHost host;
    private LinearLayout shelf;
    private ScrollView shelfScroll;
    private int pending = -1;

    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { load(); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        if (b != null) pending = b.getInt("pending", -1);
        int pad = dp(12);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setPadding(pad, pad, pad, pad);

        search = new EditText(this);
        search.setHint("Search apps");
        search.setSingleLine();
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int c, int d) {}
            public void afterTextChanged(Editable s) { filter(); }
        });
        root.addView(search);

        widgets = AppWidgetManager.getInstance(this);
        host = new AppWidgetHost(this, 1);
        shelf = new LinearLayout(this);
        shelf.setOrientation(LinearLayout.VERTICAL);
        shelfScroll = new ScrollView(this);
        shelfScroll.addView(shelf);
        root.addView(shelfScroll, new LinearLayout.LayoutParams(-1, 0, 1));

        grid = new GridView(this);
        grid.setNumColumns(4);
        grid.setVerticalSpacing(dp(18));
        adapter = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int i) { return shown.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View v, ViewGroup parent) {
                TextView t = v != null ? (TextView) v : new TextView(MainActivity.this);
                App a = shown.get(i);
                android.graphics.drawable.BitmapDrawable d =
                        new android.graphics.drawable.BitmapDrawable(getResources(), a.icon);
                d.setBounds(0, 0, dp(58), dp(58));
                t.setCompoundDrawables(null, d, null, null);
                t.setCompoundDrawablePadding(dp(6));
                t.setText(a.label);
                t.setTextSize(12);
                t.setTextColor(0xFFD2DEED);
                t.setShadowLayer(4, 0, 1, 0xFF000000);
                t.setGravity(Gravity.CENTER_HORIZONTAL);
                t.setMaxLines(1);
                t.setEllipsize(TextUtils.TruncateAt.END);
                return t;
            }
        };
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, i, id) -> {
            startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(shown.get(i).name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        });
        grid.setOnItemLongClickListener((p, v, i, id) -> { menu(shown.get(i)); return true; });
        root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout bar = new LinearLayout(this);
        toggle = new Button(this);
        toggle.setOnClickListener(v -> show(!drawer));
        bar.addView(toggle, new LinearLayout.LayoutParams(0, -2, 1));
        Button add = new Button(this);
        add.setText("Widgets");
        add.setOnClickListener(v -> widgetMenu());
        bar.addView(add, new LinearLayout.LayoutParams(0, -2, 1));
        Button set = new Button(this);
        set.setText("Set as home");
        set.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)));
        bar.addView(set, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(bar);
        setContentView(root);

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packages, f);
        for (int id : widgetIds()) place(id);
        show(false);
        load();
    }

    @Override protected void onStart() { super.onStart(); host.startListening(); }

    @Override protected void onStop() { host.stopListening(); super.onStop(); }

    private List<Integer> widgetIds() {
        List<Integer> ids = new ArrayList<>();
        for (String s : prefs.getString("widgets", "").split(",")) if (!s.isEmpty()) ids.add(Integer.parseInt(s));
        return ids;
    }

    private void saveIds(List<Integer> ids) {
        StringBuilder b = new StringBuilder();
        for (int id : ids) b.append(id).append(',');
        prefs.edit().putString("widgets", b.toString()).apply();
    }

    private void widgetMenu() {
        List<Integer> ids = widgetIds();
        List<String> items = new ArrayList<>();
        items.add("Add a widget");
        for (int id : ids) {
            AppWidgetProviderInfo info = widgets.getAppWidgetInfo(id);
            items.add("Remove " + (info == null ? "missing widget" : info.loadLabel(getPackageManager())));
        }
        new AlertDialog.Builder(this).setItems(items.toArray(new String[0]), (d, i) -> {
            if (i == 0) { pick(); return; }
            int id = ids.remove(i - 1);
            host.deleteAppWidgetId(id);
            saveIds(ids);
            shelf.removeViewAt(i - 1);
        }).show();
    }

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

    private void keep() {
        if (pending < 0) return;
        List<Integer> ids = widgetIds();
        ids.add(pending);
        saveIds(ids);
        place(pending);
        pending = -1;
    }

    private void place(int id) {
        AppWidgetProviderInfo info = widgets.getAppWidgetInfo(id);
        if (info == null) { shelf.addView(new View(this), new LinearLayout.LayoutParams(-1, 0)); return; }
        AppWidgetHostView view = host.createView(this, id, info);
        int height = Math.max(info.minHeight, dp(110));
        int width = Math.round((getResources().getDisplayMetrics().widthPixels - dp(24)) / getResources().getDisplayMetrics().density);
        int tall = Math.round(height / getResources().getDisplayMetrics().density);
        view.updateAppWidgetSize(null, width, tall, width, tall);
        shelf.addView(view, new LinearLayout.LayoutParams(-1, height));
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 1 && request != 2) return;
        if (result != RESULT_OK) { if (pending >= 0) host.deleteAppWidgetId(pending); pending = -1; }
        else if (request == 1) configure();
        else keep();
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("pending", pending); }

    @Override protected void onDestroy() {
        unregisterReceiver(packages);
        worker.shutdown();
        super.onDestroy();
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); show(false); }

    @Override public void onBackPressed() { show(false); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void load() {
        final int size = dp(58);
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
            ui.post(() -> { all.clear(); all.addAll(found); filter(); });
        });
    }

    private Set<String> pinned() {
        return new HashSet<>(prefs.getStringSet("pinned", new HashSet<>()));
    }

    private void show(boolean open) {
        drawer = open;
        search.setVisibility(open ? View.VISIBLE : View.GONE);
        search.setText("");
        shelfScroll.setVisibility(open ? View.GONE : View.VISIBLE);
        toggle.setText(open ? "Home" : "All apps");
        grid.setBackgroundColor(open ? 0xE605060D : 0);
        filter();
    }

    private void filter() {
        String q = search.getText().toString().toLowerCase(Locale.ROOT).trim();
        Set<String> pins = pinned();
        shown.clear();
        for (App a : all)
            if (drawer ? a.label.toLowerCase(Locale.ROOT).contains(q) : pins.contains(a.key)) shown.add(a);
        adapter.notifyDataSetChanged();
    }

    private void menu(App a) {
        Set<String> pins = pinned();
        boolean on = pins.contains(a.key);
        String[] items = {on ? "Remove from home" : "Add to home", "App info"};
        new AlertDialog.Builder(this).setTitle(a.label).setItems(items, (d, i) -> {
            if (i == 0) {
                if (on) pins.remove(a.key); else pins.add(a.key);
                prefs.edit().putStringSet("pinned", pins).apply();
                filter();
            } else {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + a.name.getPackageName())));
            }
        }).show();
    }
}
