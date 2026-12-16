package in.arceas.titaniumnoir;

import android.app.Activity;
import android.app.AlertDialog;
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

    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { load(); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("home", MODE_PRIVATE);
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
        show(false);
        load();
    }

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
