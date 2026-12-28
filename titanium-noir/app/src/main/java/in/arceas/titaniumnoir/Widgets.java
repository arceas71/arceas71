package in.arceas.titaniumnoir;

import android.app.Activity;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Log;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Hosts widgets: finds them, asks permission to use them and settles them on the home screen. */
final class Widgets {
    static final int BIND = 11, CONFIGURE = 12;
    private static final int HOST = 1;
    private static final String TAG = "TitaniumNoir";

    // ------------------------------------------------------------------ hosting

    private static final class Job {
        final int id;
        final ComponentName provider;
        final Pick.Want where;
        final boolean setup;

        Job(int id, ComponentName provider, Pick.Want where, boolean setup) {
            this.id = id;
            this.provider = provider;
            this.where = where;
            this.setup = setup;
        }
    }

    private final MainActivity a;
    private final SharedPreferences prefs;
    private final Map<Integer, WidgetBox> boxes = new HashMap<>();
    private final List<Pick.Want> queue = new ArrayList<>();
    private Job job;
    /** A widget's setup screen was started, and whether the launcher has gone to the background for it since. */
    private boolean configuring, away;
    private int added, missing, skipped;
    final AppWidgetManager manager;
    final AppWidgetHost host;

    Widgets(MainActivity a) {
        this.a = a;
        manager = AppWidgetManager.getInstance(a);
        host = new AppWidgetHost(a, HOST) {
            @Override protected AppWidgetHostView onCreateView(Context c, int id, AppWidgetProviderInfo info) {
                return new WidgetBox(c);
            }
        };
        prefs = a.getSharedPreferences("widgets", Context.MODE_PRIVATE);
        restore();
    }

    void listen(boolean on) {
        try {
            if (on) host.startListening();
            else host.stopListening();
        } catch (RuntimeException e) {
            Log.w(TAG, "widget host", e);
        }
    }

    /** The view for a widget, kept so it can move between pages without starting over. */
    WidgetBox view(int id) {
        WidgetBox box = boxes.get(id);
        if (box != null) return box;
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
        if (info == null) return null;
        try {
            box = (WidgetBox) host.createView(a, id, info);
        } catch (RuntimeException e) {
            Log.w(TAG, "widget " + id, e);
            return null;
        }
        boxes.put(id, box);
        return box;
    }

    /** Tells a widget how much room it has, in pixels. */
    void size(WidgetBox box, int width, int height) {
        float d = a.getResources().getDisplayMetrics().density;
        int w = Math.round(width / d), h = Math.round(height / d);
        box.updateAppWidgetSize(null, w, h, w, h);
    }

    /** How many cells of the home grid a widget takes when it is added, as {columns, rows}. */
    int[] cells(AppWidgetProviderInfo info) {
        Metrics m = a.metrics;
        int cols = Pick.cells(info.minWidth, m.cellW, m.pad, Metrics.COLS), rows = Pick.cells(info.minHeight, m.cellH, m.pad, Metrics.ROWS);
        if (Build.VERSION.SDK_INT >= 31) {
            if (info.targetCellWidth > 0) cols = Math.min(Metrics.COLS, info.targetCellWidth);
            if (info.targetCellHeight > 0) rows = Math.min(Metrics.ROWS, info.targetCellHeight);
        }
        return new int[]{cols, rows};
    }

    void forget(int id) {
        boxes.remove(id);
        host.deleteAppWidgetId(id);
    }

    /** Drops a half-finished job left over from an earlier run. */
    void reset() {
        if (job != null) forget(job.id);
        job = null;
        queue.clear();
        saveJob();
    }

    List<Pick.Option> installed() {
        PackageManager pm = a.getPackageManager();
        List<Pick.Option> out = new ArrayList<>();
        for (AppWidgetProviderInfo p : manager.getInstalledProviders()) {
            String pkg = p.provider.getPackageName(), app = pkg;
            try {
                app = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
            } catch (PackageManager.NameNotFoundException ignored) {
                // keep the package name
            }
            out.add(new Pick.Option(pkg, app, p.loadLabel(pm), p.minWidth, p.minHeight, p));
        }
        return out;
    }

    // ------------------------------------------------------------------ adding one

    /** Starts adding one widget: permission, setup screen if it has one, then a place on the screen. */
    void add(ComponentName provider, Pick.Want where, boolean setup) {
        if (job != null) {
            a.toast("Still adding another widget");
            return;
        }
        job = new Job(host.allocateAppWidgetId(), provider, where, setup);
        saveJob();
        Log.i(TAG, "adding widget " + provider.flattenToShortString());
        if (manager.bindAppWidgetIdIfAllowed(job.id, provider)) {
            configure();
            return;
        }
        Intent ask = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, job.id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider);
        try {
            a.startActivityForResult(ask, BIND);
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "bind", e);
            stop("Could not ask for permission");
        }
    }

    /** Passes on what an activity returned. False if it was not about widgets. */
    boolean result(int request, int code) {
        if (request != BIND && request != CONFIGURE) return false;
        configuring = away = false;
        if (job == null) return true;
        if (code != Activity.RESULT_OK) {
            skip();
        } else if (request == BIND) {
            configure();
        } else {
            done();
        }
        return true;
    }

    private void configure() {
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(job.id);
        boolean optional = Build.VERSION.SDK_INT >= 28 && info != null
                && (info.widgetFeatures & AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0;
        if (info != null && info.configure != null && !optional) {
            try {
                host.startAppWidgetConfigureActivityForResult(a, job.id, 0, CONFIGURE, null);
                configuring = true;
                away = false;
                return;
            } catch (ActivityNotFoundException | SecurityException e) {
                Log.w(TAG, "configure", e);
            }
        }
        done();
    }

    /** The launcher went to the background: if a setup screen is the reason, remember it. */
    void paused() {
        if (job != null && configuring) away = true;
    }

    /**
     * The launcher is on screen again. A widget's setup screen that is still open somewhere else and gave no
     * answer (Gmail's can stay on its welcome pages) counts as backed out of, so the rest of the setup carries on.
     */
    void resumed() {
        if (job == null || !configuring || !away) return;
        configuring = away = false;
        Log.i(TAG, "setup screen left without an answer");
        skip();
    }

    private void done() {
        Job j = job;
        job = null;
        saveJob();
        if (place(j)) {
            added++;
            a.home.rebuild();
            if (!j.setup) a.home.goTo(a.store.pageOf(j.id), true);
        } else {
            forget(j.id);
            a.toast("No room for that widget");
        }
        next();
    }

    /** Backing out of one widget's permission or setup screen leaves the others of the setup to carry on. */
    private void skip() {
        Job j = job;
        job = null;
        forget(j.id);
        saveJob();
        Log.i(TAG, "skipped " + j.provider.flattenToShortString());
        if (j.setup) {
            skipped++;
            next();
        } else {
            a.toast("Widget not added");
        }
    }

    private void stop(String why) {
        if (job != null) forget(job.id);
        job = null;
        queue.clear();
        saveJob();
        a.toast(why);
        Log.i(TAG, "widgets stopped: " + why);
    }

    private boolean place(Job j) {
        Store s = a.store;
        Pick.Want w = j.where;
        int page = w.page, x = w.x, y = w.y;
        if (page >= 0 && x >= 0) {
            // A stand-in clock or search bar in the way gives its place to the real widget.
            for (int i = s.items.length() - 1; i >= 0; i--) {
                JSONObject o = s.items.optJSONObject(i);
                if (o != null && (Store.is(o, "clock") || Store.is(o, "search")) && overlaps(o, page, x, y, w.w, w.h)) {
                    s.items.remove(i);
                }
            }
        }
        if (page < 0 || x < 0 || !s.free(page, x, y, w.w, w.h, null)) {
            int[] at = s.room(Math.max(0, a.home.page()), w.w, w.h);
            if (at == null) return false;
            page = at[0];
            x = at[1];
            y = at[2];
        }
        JSONObject o = Store.item("widget", page, x, y, w.w, w.h);
        Store.set(o, "id", j.id);
        Store.set(o, "pkg", j.provider.getPackageName());
        s.add(o);
        return true;
    }

    private static boolean overlaps(JSONObject o, int page, int x, int y, int w, int h) {
        return o.optInt("p") == page && o.optInt("x") < x + w && x < o.optInt("x") + o.optInt("w")
                && o.optInt("y") < y + h && y < o.optInt("y") + o.optInt("h");
    }

    // ------------------------------------------------------------------ setting up the usual ones

    /** Adds the widgets of SETUP that are installed and not on the home screen yet. */
    void setup() {
        if (job != null) return;
        queue.clear();
        for (Pick.Want w : Pick.SETUP) queue.add(w);
        added = missing = skipped = 0;
        saveJob();
        next();
    }

    private void next() {
        while (job == null && !queue.isEmpty()) {
            Pick.Want w = queue.remove(0);
            saveJob();
            Pick.Option o = Pick.choose(w.key, installed());
            if (o == null) {
                missing++;
                Log.i(TAG, "no widget for " + w.key);
                continue;
            }
            AppWidgetProviderInfo info = (AppWidgetProviderInfo) o.handle;
            if (onScreen(info.provider)) continue;
            add(info.provider, w, true);
        }
        if (job == null && added + missing + skipped > 0) {
            a.home.goTo(0, true);
            a.toast(added + " added" + (missing > 0 ? ", " + missing + " not installed" : "")
                    + (skipped > 0 ? ", " + skipped + " skipped" : ""));
            Log.i(TAG, "setup finished: " + added + " added, " + missing + " missing, " + skipped + " skipped");
            added = missing = skipped = 0;
        }
    }

    private boolean onScreen(ComponentName provider) {
        JSONArray items = a.store.items;
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (!Store.is(o, "widget")) continue;
            AppWidgetProviderInfo info = manager.getAppWidgetInfo(o.optInt("id"));
            if (info != null && info.provider.equals(provider)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ surviving a restart

    private void saveJob() {
        SharedPreferences.Editor e = prefs.edit();
        if (job == null) {
            e.remove("job");
        } else {
            JSONObject o = new JSONObject();
            Store.set(o, "id", job.id);
            Store.set(o, "provider", job.provider.flattenToString());
            Store.set(o, "setup", job.setup);
            Store.set(o, "key", job.where.key);
            Store.set(o, "p", job.where.page);
            Store.set(o, "x", job.where.x);
            Store.set(o, "y", job.where.y);
            Store.set(o, "w", job.where.w);
            Store.set(o, "h", job.where.h);
            e.putString("job", o.toString());
        }
        JSONArray q = new JSONArray();
        for (Pick.Want w : queue) q.put(w.key);
        e.putString("queue", q.toString());
        e.apply();
    }

    private void restore() {
        try {
            String saved = prefs.getString("job", null);
            if (saved != null) {
                JSONObject o = new JSONObject(saved);
                ComponentName provider = ComponentName.unflattenFromString(o.getString("provider"));
                if (provider != null) {
                    Pick.Want w = new Pick.Want(o.optString("key"), o.optInt("p"), o.optInt("x"), o.optInt("y"), o.optInt("w"), o.optInt("h"));
                    job = new Job(o.getInt("id"), provider, w, o.optBoolean("setup"));
                }
            }
            JSONArray q = new JSONArray(prefs.getString("queue", "[]"));
            for (int i = 0; i < q.length(); i++)
                for (Pick.Want w : Pick.SETUP) if (w.key.equals(q.optString(i))) queue.add(w);
        } catch (JSONException broken) {
            job = null;
            queue.clear();
        }
    }
}
