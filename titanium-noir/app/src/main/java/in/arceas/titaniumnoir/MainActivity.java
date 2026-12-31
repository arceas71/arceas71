package in.arceas.titaniumnoir;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;

/** The launcher. It is the home screen and the app drawer, with the titanium icons. */
public class MainActivity extends Activity {
    private static final String TAG = "TitaniumNoir";
    private static final int ROLE = 21;

    /**
     * Opening the app from an icon and pressing Home start two separate launcher screens, in two tasks.
     * Both would keep their own copy of the layout, so only the newest one is allowed to live.
     */
    private static MainActivity current;

    Metrics metrics;
    Store store;
    Home home;
    Bin bin;
    Widgets widgets;
    Dnd dnd;
    Menus menus;
    Pager root;

    private Icons icons;
    private DrawerView drawer;
    private SharedPreferences prefs;
    private final Map<String, Icons.App> apps = new LinkedHashMap<>();
    private final List<Icons.App> list = new ArrayList<>();
    /** Reads the list of apps. */
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    /** Draws icons, a few at a time: the Narzo is slow enough that one at a time takes half a minute. */
    private final ExecutorService painters = Executors.newFixedThreadPool(
            Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)), task -> new Thread(() -> {
                Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT + 4); // a little behind the screen itself
                task.run();
            }, "noir-icons"));
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean refreshing = new AtomicBoolean();
    private Motion.Chase drawerChase;
    private float drawerOpen;
    private volatile int generation;
    private boolean wantsSetup;
    /** Set when the launcher went out of sight, so coming back plays the small welcome. */
    private boolean away;

    /** An app counts as new for this long after it was installed or updated, unless it is opened. */
    private static final long NEW = 3L * 24 * 60 * 60 * 1000;

    private final Runnable reload = () -> load(false);
    private final Runnable refresh = () -> {
        refreshing.set(false);
        home.refresh();
        drawer.refresh();
    };

    private final BroadcastReceiver packageChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String pkg = i.getData() == null ? null : i.getData().getSchemeSpecificPart();
            Log.i(TAG, "package " + i.getAction() + " " + pkg);
            boolean gone = Intent.ACTION_PACKAGE_REMOVED.equals(i.getAction())
                    && !i.getBooleanExtra(Intent.EXTRA_REPLACING, false);
            if (gone && pkg != null) store.forget(pkg);
            ui.removeCallbacks(reload);
            ui.postDelayed(reload, 1000);
        }
    };

    private final BroadcastReceiver clockTicks = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { home.tick(); }
    };

    // ------------------------------------------------------------------ starting up

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        MainActivity older = current;
        current = this;
        if (older != null && older != this && !older.isFinishing() && !older.isDestroyed()
                && !older.isChangingConfigurations()) {
            Log.i(TAG, "closing the older launcher screen");
            older.finishAndRemoveTask();
        }
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        Ui.load(prefs);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        DisplayMetrics real = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(real);
        metrics = new Metrics(real.widthPixels, real.heightPixels, statusBar(), navigationBar());
        Log.i(TAG, "metrics " + metrics.w + "x" + metrics.h + " status=" + metrics.statusBar + " left=" + metrics.left
                + " top=" + metrics.top + " cellW=" + metrics.cellW + " cellH=" + metrics.cellH
                + " icon=" + metrics.icon + " dotsY=" + metrics.dotsY + " dockTop=" + metrics.dockTop);

        drawerChase = new Motion.Chase(this);
        icons = new Icons(this);
        Log.i(TAG, "icon style " + icons.level() + " at start");
        store = new Store(prefs, key -> apps.isEmpty() || apps.containsKey(key));
        widgets = new Widgets(this);
        if (saved == null) widgets.reset();
        dnd = new Dnd(this, metrics);
        menus = new Menus(this, metrics);
        home = new Home(this, metrics);
        home.effect(prefs.getInt("effect", Home.CASCADE));
        bin = new Bin(this, metrics);
        drawer = new DrawerView(this, metrics, new DrawerView.Listener() {
            @Override public void launch(Icons.App app, View from) { MainActivity.this.launch(app, from); }

            @Override public void hold(Icons.App app, Tile tile) { dnd.lift(app, tile); }

            @Override public void settings() { menus.settings(); }
        });
        drawer.setVisibility(View.GONE);

        root = new Pager(this, gestures);
        root.addView(home, new FrameLayout.LayoutParams(-1, -1));
        root.addView(drawer, new FrameLayout.LayoutParams(-1, -1));
        root.addView(bin, new FrameLayout.LayoutParams(-1, bin.strip(), Gravity.TOP));
        root.setOnDragListener(dnd::onDrag);
        setContentView(root);

        IntentFilter packagesFilter = new IntentFilter();
        packagesFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        packagesFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packagesFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packagesFilter.addDataScheme("package");
        registerReceiver(packageChanges, packagesFilter);
        IntentFilter ticks = new IntentFilter(Intent.ACTION_TIME_TICK);
        ticks.addAction(Intent.ACTION_TIME_CHANGED);
        ticks.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(clockTicks, ticks);
        start();
    }

    /**
     * Shows the home screen from the list of apps and the icons kept on disk, so it is there at once.
     * Asking the system what is installed takes a while, and happens afterwards. The very first
     * start has nothing kept, and waits for it.
     */
    private void start() {
        List<Icons.App> kept = icons.restore();
        if (kept.isEmpty()) {
            load(true);
            return;
        }
        long begin = SystemClock.uptimeMillis();
        adopt(kept);
        List<Icons.App> order = ordered(kept);
        for (Icons.App x : order) {
            if (SystemClock.uptimeMillis() - begin > 150) break; // the rest comes in behind the screen
            if (x.icon == null) icons.load(x);
        }
        Log.i(TAG, "home shown from the kept list in " + (SystemClock.uptimeMillis() - begin) + " ms");
        draw(++generation, kept);
        load(false);
    }

    private int statusBar() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    /** Gesture navigation takes no room; the three buttons do. */
    private int navigationBar() {
        try {
            if (Settings.Secure.getInt(getContentResolver(), "navigation_mode", 0) == 2) return 0;
        } catch (RuntimeException ignored) {
            // fall through to the size of the buttons
        }
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    @Override protected void onStart() {
        super.onStart();
        widgets.listen(true);
        if (!list.isEmpty()) {
            freshen();
            soon();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        widgets.resumed();
        if (away) {
            away = false;
            home.enter();
        }
    }

    @Override protected void onPause() {
        widgets.paused();
        super.onPause();
    }

    @Override protected void onStop() {
        widgets.listen(false);
        closeDrawer(false);
        home.edit(false, false);
        away = true;
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (current == this) current = null;
        unregisterReceiver(packageChanges);
        unregisterReceiver(clockTicks);
        stopDrawer();
        home.stop();
        generation++;
        worker.shutdownNow();
        painters.shutdownNow();
        super.onDestroy();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        Log.i(TAG, "home pressed");
        menus.closeAll();
        if (home.editing()) home.edit(false);
        if (drawerOpen > 0) closeDrawer(true);
        else home.goTo(0, true);
    }

    @Override public void onBackPressed() {
        if (menus.any()) menus.close();
        else if (home.editing()) home.edit(false);
        else if (drawerOpen > 0) closeDrawer(true);
        else if (home.page() != 0) home.goTo(0, true);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (widgets.result(request, result)) return;
        if (request == ROLE && wantsSetup) {
            wantsSetup = false;
            widgets.setup();
        }
    }

    // ------------------------------------------------------------------ the apps

    /**
     * Reads the installed apps, then draws their icons: the ones on the home screen first.
     * Unless forced, nothing happens when the apps are the same as before, because the system
     * announces package changes far more often than the list of launcher apps really changes.
     */
    private void load(boolean force) {
        try {
            worker.execute(() -> {
                List<Icons.App> found = icons.list();
                ui.post(() -> {
                    if (!force && same(found)) return;
                    final int mine = ++generation;
                    adopt(found);
                    draw(mine, found);
                    try {
                        worker.execute(() -> icons.save(found));
                    } catch (RuntimeException closed) {
                        Log.w(TAG, "app list not kept", closed);
                    }
                });
            });
        } catch (RuntimeException closed) {
            Log.w(TAG, "apps not read", closed);
        }
    }

    private boolean same(List<Icons.App> found) {
        if (found.size() != list.size()) return false;
        for (int i = 0; i < found.size(); i++) {
            Icons.App x = found.get(i), y = list.get(i);
            if (!x.key.equals(y.key) || !x.label.equals(y.label) || x.updated != y.updated) return false;
        }
        return true;
    }

    private void adopt(List<Icons.App> found) {
        Map<String, Icons.App> before = new HashMap<>(apps);
        apps.clear();
        list.clear();
        for (Icons.App x : found) {
            Icons.App old = before.get(x.key);
            // An app that did not change keeps the icon it has, so nothing blinks when the list is read again.
            if (old != null && old.icon != null && old.updated == x.updated) x.icon = old.icon;
            apps.put(x.key, x);
            list.add(x);
        }
        freshen();
        boolean fresh = !store.load();
        if (fresh) defaults();
        drawer.setApps(list);
        home.rebuild();
        Log.i(TAG, "home ready, apps=" + list.size());
        if (!prefs.getBoolean("welcomed", false)) {
            prefs.edit().putBoolean("welcomed", true).apply();
            menus.welcome();
        }
    }

    /** The home screen first (the first page, then the bottom row, then the others), then everything else. */
    private List<Icons.App> ordered(List<Icons.App> found) {
        Map<String, Icons.App> byKey = new HashMap<>();
        for (Icons.App x : found) byKey.put(x.key, x);
        Set<String> seen = new LinkedHashSet<>();
        for (int page : new int[]{0, Metrics.DOCK, 1, 2}) seen.addAll(store.keys(page));
        List<Icons.App> order = new ArrayList<>();
        for (String key : seen) {
            Icons.App x = byKey.get(key);
            if (x != null) order.add(x);
        }
        for (Icons.App x : found) if (!seen.contains(x.key)) order.add(x);
        return order;
    }

    private void draw(int mine, List<Icons.App> found) {
        List<Icons.App> order = ordered(found);
        AtomicInteger left = new AtomicInteger(order.size());
        try {
            for (Icons.App x : order) {
                painters.execute(() -> {
                    if (mine != generation) return;
                    if (x.icon == null) icons.draw(x);
                    if (mine != generation) return;
                    soon();
                    if (left.decrementAndGet() == 0) {
                        icons.prune(found);
                        Log.i(TAG, "icons ready " + order.size());
                    }
                });
            }
        } catch (RuntimeException closed) {
            Log.w(TAG, "icons not drawn", closed);
        }
        if (order.isEmpty()) Log.i(TAG, "icons ready 0");
    }

    /** Asks for a redraw, at most one in a short while, however many icons arrive meanwhile. */
    private void soon() {
        if (refreshing.compareAndSet(false, true)) ui.postDelayed(refresh, 80);
    }

    /** Marks the apps that are new: installed or updated lately, and not opened from here since. */
    private void freshen() {
        long now = System.currentTimeMillis();
        int count = 0;
        for (Icons.App x : list) {
            long opened = prefs.getLong("opened:" + x.name.getPackageName(), 0);
            x.fresh = x.updated > opened && now - x.updated < NEW;
            if (x.fresh) count++;
        }
        if (count != dots) {
            dots = count;
            Log.i(TAG, "new-app dots: " + count);
        }
    }

    private int dots = -1;

    Icons.App app(String key) { return apps.get(key); }

    /** The titanium icon of the first launcher app of a package, or null while it is still being drawn. */
    Bitmap iconOf(String pkg) {
        for (Icons.App x : list) if (x.icon != null && x.name.getPackageName().equals(pkg)) return x.icon;
        return null;
    }

    int effect() { return home.effect(); }

    /** How the pages move when they turn. It is kept, and shown at once by turning to the next page and back. */
    void effect(int effect) {
        prefs.edit().putInt("effect", effect).apply();
        home.effect(effect);
        Log.i(TAG, "page effect " + effect);
        int page = home.page();
        home.goTo(page == Metrics.PAGES - 1 ? page - 1 : page + 1, true);
        ui.postDelayed(() -> home.goTo(page, true), 700);
    }

    List<Icons.App> members(JSONObject folder) {
        List<Icons.App> out = new ArrayList<>();
        JSONArray keys = folder.optJSONArray("keys");
        if (keys != null) {
            for (int i = 0; i < keys.length(); i++) {
                Icons.App x = apps.get(keys.optString(i));
                if (x != null) out.add(x);
            }
        }
        return out;
    }

    void launch(Icons.App app, View from) {
        prefs.edit().putLong("opened:" + app.name.getPackageName(), System.currentTimeMillis()).apply();
        freshen();
        soon();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(app.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i, zoomFrom(from));
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("Could not open " + app.label);
        }
    }

    /** The app opens out of the icon that was tapped, not out of the whole cell with its name. */
    private Bundle zoomFrom(View from) {
        if (from == null || from.getWidth() == 0) return null;
        try {
            RectF icon = from instanceof Tile ? ((Tile) from).iconBox() : new RectF(0, 0, from.getWidth(), from.getHeight());
            return ActivityOptions.makeScaleUpAnimation(from, Math.round(icon.left), Math.round(icon.top),
                    Math.round(icon.width()), Math.round(icon.height())).toBundle();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * What an app offers on a long press, such as "New chat" or "New tab". Only the home app may ask for
     * these, so there are none until this has been made the home app.
     */
    List<ShortcutInfo> shortcuts(Icons.App app) {
        List<ShortcutInfo> out = new ArrayList<>();
        try {
            LauncherApps apps = getSystemService(LauncherApps.class);
            if (apps == null || !apps.hasShortcutHostPermission()) return out;
            List<ShortcutInfo> all = apps.getShortcuts(new LauncherApps.ShortcutQuery()
                    .setPackage(app.name.getPackageName())
                    .setActivity(app.name)
                    .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                            | LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST), Process.myUserHandle());
            if (all == null) return out;
            for (ShortcutInfo x : all) if (x.isEnabled() && x.getShortLabel() != null) out.add(x);
            Collections.sort(out, (x, y) -> Integer.compare(x.getRank(), y.getRank()));
            Log.i(TAG, "shortcuts for " + app.label + ": " + out.size());
        } catch (RuntimeException e) {
            Log.w(TAG, "shortcuts for " + app.label, e);
            out.clear();
        }
        return out.size() > 4 ? new ArrayList<>(out.subList(0, 4)) : out;
    }

    /** The little picture an app gives to one of its shortcuts, or null. */
    Drawable shortcutIcon(ShortcutInfo shortcut) {
        try {
            LauncherApps apps = getSystemService(LauncherApps.class);
            return apps == null ? null
                    : apps.getShortcutIconDrawable(shortcut, getResources().getDisplayMetrics().densityDpi);
        } catch (RuntimeException e) {
            return null;
        }
    }

    void startShortcut(ShortcutInfo shortcut) {
        try {
            getSystemService(LauncherApps.class).startShortcut(shortcut, null, null);
            Log.i(TAG, "shortcut " + shortcut.getShortLabel() + " of " + shortcut.getPackage() + " started");
        } catch (RuntimeException e) {
            Log.w(TAG, "shortcut " + shortcut.getId(), e);
            toast("Could not open " + shortcut.getShortLabel());
        }
    }

    void info(Icons.App app) {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + app.name.getPackageName())));
    }

    void uninstall(Icons.App app) {
        try {
            startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.name.getPackageName())));
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("Could not uninstall " + app.label);
        }
    }

    void addToHome(Icons.App app) {
        int[] at = store.room(home.page(), 1, 1);
        if (at == null) {
            toast("Home is full");
            return;
        }
        JSONObject o = Store.item("app", at[0], at[1], at[2], 1, 1);
        Store.set(o, "key", app.key);
        store.add(o);
        closeDrawer(true);
        home.rebuild();
        home.goTo(at[0], true);
        home.pop(o, 240); // once the drawer has mostly gone
    }

    void openFolder(JSONObject folder) { menus.folder(folder); }

    /** Pulls the notifications down, as a swipe down on the Realme home screen does. */
    void notifications() {
        try {
            Object bar = getSystemService("statusbar");
            bar.getClass().getMethod("expandNotificationsPanel").invoke(bar);
            Log.i(TAG, "notifications pulled down");
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(TAG, "notifications could not be pulled down", e);
        }
    }

    void openClock() {
        try {
            startActivity(new Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("No clock app found");
        }
    }

    void openSearch() {
        Intent google = getPackageManager().getLaunchIntentForPackage("com.google.android.googlequicksearchbox");
        try {
            if (google != null) startActivity(google);
            else openDrawer();
        } catch (ActivityNotFoundException | SecurityException e) {
            openDrawer();
        }
    }

    boolean itemMenu(JSONObject o, boolean lit) { return menus.item(o, lit); }

    boolean appMenu(String key, View from, boolean lit) { return menus.app(key, from, lit); }

    boolean folderAppMenu(JSONObject folder, String key, View from, boolean lit) { return menus.folderApp(folder, key, from, lit); }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // ------------------------------------------------------------------ first layout

    private Icons.App find(String... specs) {
        for (String spec : specs) {
            boolean byPackage = spec.startsWith("pkg:");
            String want = byPackage ? spec.substring(4) : spec;
            for (Icons.App x : list)
                if (byPackage ? x.name.getPackageName().equals(want) : x.label.equalsIgnoreCase(want)) return x;
        }
        return null;
    }

    private void put(int page, int x, int y, String... specs) {
        Icons.App x0 = find(specs);
        if (x0 == null) return;
        JSONObject o = Store.item("app", page, x, y, 1, 1);
        Store.set(o, "key", x0.key);
        store.items.put(o);
    }

    private void putFolder(String name, int page, int x, int y, String[]... groups) {
        JSONArray keys = new JSONArray();
        Set<String> seen = new LinkedHashSet<>();
        for (String[] specs : groups) {
            Icons.App found = find(specs);
            if (found != null && seen.add(found.key)) keys.put(found.key);
        }
        if (keys.length() == 0) return;
        JSONObject o = Store.item("folder", page, x, y, 1, 1);
        Store.set(o, "name", name);
        Store.set(o, "keys", keys);
        store.items.put(o);
    }

    private static String[] one(String... specs) { return specs; }

    /** The layout the Realme home screen had, built from whichever of its apps are installed. */
    private void defaults() {
        store.items = new JSONArray();
        store.items.put(Store.item("clock", 0, 0, 0, 3, 2));
        store.items.put(Store.item("search", 0, 0, 4, 5, 1));
        putFolder("Google", 0, 0, 5, one("Google"), one("Gmail"), one("Maps"), one("YouTube"), one("Drive"),
                one("YT Music", "YouTube Music"), one("Google TV"), one("pkg:com.google.android.apps.photos", "Photos"),
                one("Contacts"));
        put(0, 1, 5, "Play Store");
        put(0, 2, 5, "Calendar");
        put(0, 3, 5, "Settings");
        putFolder("Tools", 0, 4, 5, one("Clone Phone"), one("Clock"), one("Camera"), one("Calculator"), one("Compass"));
        put(1, 3, 0, "Music");
        put(1, 4, 0, "My Files", "Files");
        put(1, 3, 1, "Videos");
        put(1, 4, 1, "WhatsApp");
        put(Metrics.DOCK, 0, 0, "pkg:com.google.android.dialer", "pkg:com.android.dialer", "Phone");
        put(Metrics.DOCK, 1, 0, "Chrome");
        put(Metrics.DOCK, 2, 0, "pkg:com.coloros.gallery3d", "pkg:com.oplus.gallery3d", "pkg:com.android.gallery3d", "Gallery", "Photos");
        put(Metrics.DOCK, 3, 0, "pkg:com.google.android.apps.messaging", "pkg:com.android.mms", "Messages");
        put(Metrics.DOCK, 4, 0, "Camera");
        store.save();
    }

    // ------------------------------------------------------------------ settings

    /** First the home role, if this is not the home app yet, then the widgets. */
    void beginSetup() {
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager r = getSystemService(RoleManager.class);
            if (r != null && r.isRoleAvailable(RoleManager.ROLE_HOME) && !r.isRoleHeld(RoleManager.ROLE_HOME)) {
                wantsSetup = true;
                try {
                    startActivityForResult(r.createRequestRoleIntent(RoleManager.ROLE_HOME), ROLE);
                    return;
                } catch (ActivityNotFoundException | SecurityException e) {
                    wantsSetup = false;
                }
            }
        }
        widgets.setup();
    }

    void becomeHome() {
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager r = getSystemService(RoleManager.class);
            if (r != null && r.isRoleAvailable(RoleManager.ROLE_HOME)) {
                if (r.isRoleHeld(RoleManager.ROLE_HOME)) {
                    toast("Already your home app");
                    return;
                }
                try {
                    startActivityForResult(r.createRequestRoleIntent(RoleManager.ROLE_HOME), ROLE);
                    return;
                } catch (ActivityNotFoundException | SecurityException e) {
                    Log.w(TAG, "role", e);
                }
            }
        }
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        } catch (ActivityNotFoundException e) {
            toast("Settings, Apps, Default apps, Home app");
        }
    }

    void wallpaper() {
        try {
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper"));
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("No wallpaper picker found");
        }
    }

    int level() { return icons.level(); }

    /** The colour of the menus, dots and highlights. Every view takes it when it is made, so the screen is made again. */
    void accent(int index) {
        if (index == Ui.theme) return;
        Ui.save(prefs, index);
        Log.i(TAG, "accent colour " + Ui.NAMES[Ui.theme]);
        recreate();
    }

    /** Draws every icon again in another style. The ones drawn before are kept, in case it is changed back. */
    void level(int level) {
        if (level == icons.level()) return;
        Log.i(TAG, "icon style changed to " + level);
        icons.level(level);
        for (Icons.App x : list) x.icon = null;
        refresh.run();
        load(true);
    }

    void redraw() {
        icons.clear();
        for (Icons.App x : list) x.icon = null;
        refresh.run();
        load(true);
    }

    // ------------------------------------------------------------------ the drawer

    void openDrawer() { animateDrawer(1, 0f); }

    void closeDrawer(boolean animate) {
        if (drawerOpen == 0) return;
        if (animate) {
            animateDrawer(0, 0f);
        } else {
            stopDrawer();
            setDrawer(0);
            drawer.reset();
        }
    }

    /**
     * Lets the drawer go the rest of the way like a weight on a spring, carrying on at the speed the finger
     * had. It never swings past either end: past the top it would show a gap at the bottom of the screen.
     *
     * @param velocity how fast the drawer was moving, in whole drawers a second
     */
    private void animateDrawer(float to, float velocity) {
        stopDrawer();
        float stiffness = to == 1f ? 380f : 440f;
        if ((to - drawerOpen) * velocity < 0) velocity = 0; // a speed that disagrees with the move is not trusted
        float fastest = (float) Math.sqrt(stiffness) * Math.abs(to - drawerOpen); // any faster would overshoot
        velocity = Math.max(-fastest, Math.min(fastest, velocity));
        drawerChase.start(drawerOpen, to, velocity, stiffness, 1f, this::setDrawer, () -> {
            Log.i(TAG, "drawer " + (to == 1f ? "open" : "closed"));
            if (to == 0f) drawer.reset();
        });
    }

    private void stopDrawer() { drawerChase.stop(); }

    /** @param f 0 with the drawer away, 1 with it fully open */
    private void setDrawer(float f) {
        f = Math.max(0f, Math.min(1f, f));
        boolean opening = drawerOpen == 0 && f > 0;
        drawerOpen = f;
        drawer.setVisibility(f > 0 ? View.VISIBLE : View.GONE);
        if (opening) drawer.reveal();
        drawer.setTranslationY((1 - f) * metrics.h * .5f);
        drawer.setAlpha(Math.min(1f, f * 1.6f));
        home.setAlpha(1 - f);
        float s = 1 - .08f * f;
        home.setScaleX(s);
        home.setScaleY(s);
        home.setVisibility(f >= 1 ? View.INVISIBLE : View.VISIBLE);
    }

    // ------------------------------------------------------------------ swipes

    /** What a swipe that was taken over is doing: turning the pages, pulling the drawer, or pulling the notifications. */
    private static final int PAGES = 0, DRAWER = 1, SHADE = 2;

    private final Pager.Listener gestures = new Pager.Listener() {
        private int mode;
        private float from;

        @Override public boolean claim(float x, float y, boolean sideways, int direction) {
            String swipe = "swipe " + (sideways ? (direction > 0 ? "right" : "left") : (direction > 0 ? "down" : "up"))
                    + " from " + Math.round(x) + "," + Math.round(y);
            if (menus.any() || dnd.active()) {
                Log.i(TAG, swipe + " left alone: " + (menus.any() ? "a menu is open" : "an item is being dragged"));
                return false;
            }
            if (drawerOpen > 0) {
                if (sideways || direction < 0 || !drawer.atTop() || drawer.onStrip(x)) {
                    Log.i(TAG, swipe + " left to the drawer");
                    return false;
                }
                stopDrawer();
                mode = DRAWER;
                from = drawerOpen;
                return true;
            }
            if (sideways) {
                home.grab();
                mode = PAGES;
                from = home.position();
                Log.i(TAG, swipe + " turns the pages");
                return true;
            }
            if (home.editing()) {
                Log.i(TAG, swipe + " left alone: the home screen is being edited");
                return false;
            }
            if (!home.onWidget(x, y)) {
                if (direction < 0) {
                    stopDrawer();
                    mode = DRAWER;
                    from = 0;
                } else {
                    mode = SHADE;
                }
                Log.i(TAG, swipe + (mode == DRAWER ? " pulls the drawer" : " pulls the notifications"));
                return true;
            }
            Log.i(TAG, swipe + " left to the widget");
            return false;
        }

        @Override public void drag(float dx, float dy) {
            if (mode == PAGES) {
                float p = from - dx / metrics.w, last = Metrics.PAGES - 1;
                home.position(p < 0 ? p * .35f : p > last ? last + (p - last) * .35f : p);
            } else if (mode == DRAWER) {
                setDrawer(Math.max(0f, Math.min(1f, from - dy / (metrics.h * .5f))));
            }
        }

        /**
         * A quick flick goes the way the finger went. The speed alone is not trusted for the direction: when
         * touch events arrive late it can come out too small, or even backwards.
         */
        @Override public void release(float dx, float dy, float vx, float vy) {
            // Decide from where the finger really let go, not from the last move event before it.
            if (dx != 0 || dy != 0) drag(dx, dy);
            if (mode == PAGES) {
                int target = Math.round(home.position());
                if (Math.abs(vx) > 700 && dx != 0 && (vx < 0) == (dx < 0)) target = Math.round(from) + (dx < 0 ? 1 : -1);
                home.goTo(target, true, -vx / metrics.w);
            } else if (mode == DRAWER) {
                boolean up = dy < 0, flick = Math.abs(vy) > 500 && (vy < 0) == up;
                boolean open = flick ? up : drawerOpen > .4f;
                Log.i(TAG, "drawer let go at " + Math.round(drawerOpen * 100) + "% with speed " + Math.round(vy)
                        + (flick ? " (a flick)" : "") + ": " + (open ? "opens" : "closes"));
                animateDrawer(open ? 1 : 0, -vy / (metrics.h * .5f));
            } else if (dy > metrics.px(60) || (dy > metrics.px(30) && vy > 700)) {
                notifications();
            }
        }

        /** A long press on empty space starts editing the home screen: the tools come up, no menu. */
        @Override public void hold(float x, float y) {
            if (menus.any() || drawerOpen > 0 || dnd.active() || home.editing()) return;
            root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            Log.i(TAG, "hold on empty space at " + Math.round(x) + "," + Math.round(y));
            home.edit(true);
        }

        @Override public void tap(float x, float y) {
            if (home.editing()) home.edit(false);
        }
    };
}
