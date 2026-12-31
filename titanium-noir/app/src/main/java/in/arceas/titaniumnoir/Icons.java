package in.arceas.titaniumnoir;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The installed apps and their titanium icons, which are kept on disk between starts. */
final class Icons {
    static final class App {
        String key, label;
        ComponentName name;
        boolean system;
        long updated;
        /** Set when the app was just installed or updated and has not been opened from here yet. */
        boolean fresh;
        /** Only known once the system has been asked; apps that were remembered from last time have none. */
        ResolveInfo info;
        volatile Bitmap icon;
    }

    static final int SIZE = 144;

    private final PackageManager packages;
    private final String self;
    private final File folder, remembered;
    private final SharedPreferences prefs;
    /** The icon style: one of the Render levels (Deep, Balanced, Bright, Anodized, Original). */
    private volatile int level;

    Icons(Context c) {
        packages = c.getPackageManager();
        self = c.getPackageName();
        folder = new File(c.getCacheDir(), "icons");
        folder.mkdirs();
        remembered = new File(c.getFilesDir(), "apps.json");
        prefs = c.getSharedPreferences("home", Context.MODE_PRIVATE);
        // the choice is kept under a new name: the brightness chosen before the styles existed is not carried over
        level = Math.max(0, Math.min(Render.LEVELS - 1, prefs.getInt("look", Render.STANDARD)));
    }

    int level() { return level; }

    /** Chooses the style for icons drawn from now on, and keeps the choice. */
    void level(int to) {
        level = Math.max(0, Math.min(Render.LEVELS - 1, to));
        prefs.edit().putInt("look", level).apply();
    }

    /** Keeps the list of apps, so the next start can show the home screen before the system has been asked. */
    void save(List<App> apps) {
        try {
            JSONArray all = new JSONArray();
            for (App a : apps) {
                JSONObject o = new JSONObject();
                o.put("k", a.key);
                o.put("l", a.label);
                o.put("s", a.system);
                o.put("u", a.updated);
                all.put(o);
            }
            File half = new File(remembered.getPath() + ".new");
            try (FileOutputStream out = new FileOutputStream(half)) {
                out.write(all.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!half.renameTo(remembered)) Log.w("TitaniumNoir", "app list not kept");
        } catch (JSONException | IOException | RuntimeException failed) {
            Log.w("TitaniumNoir", "app list not kept", failed);
        }
    }

    /** The apps as the last start saw them, or none. These are quick to read but may be out of date. */
    List<App> restore() {
        List<App> out = new ArrayList<>();
        try (FileInputStream in = new FileInputStream(remembered)) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) all.write(buffer, 0, n);
            JSONArray list = new JSONArray(new String(all.toByteArray(), StandardCharsets.UTF_8));
            for (int i = 0; i < list.length(); i++) {
                JSONObject o = list.getJSONObject(i);
                App a = new App();
                a.key = o.getString("k");
                a.name = ComponentName.unflattenFromString(a.key);
                if (a.name == null || a.name.getPackageName().equals(self)) continue;
                a.label = o.optString("l");
                a.system = o.optBoolean("s");
                a.updated = o.optLong("u");
                out.add(a);
            }
        } catch (IOException | JSONException | RuntimeException none) {
            out.clear(); // nothing saved yet, or not readable: the first start is the slow one
        }
        return out;
    }

    /** Every app with a launcher icon, by name. Icons are filled in separately with draw(). */
    List<App> list() {
        List<App> found = new ArrayList<>();
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo r : packages.queryIntentActivities(query, 0)) {
            if (r.activityInfo.packageName.equals(self)) continue;
            App a = new App();
            a.info = r;
            a.name = new ComponentName(r.activityInfo.packageName, r.activityInfo.name);
            a.key = a.name.flattenToString();
            a.label = r.loadLabel(packages).toString().trim();
            a.system = (r.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            try {
                a.updated = packages.getPackageInfo(a.name.getPackageName(), 0).lastUpdateTime;
            } catch (PackageManager.NameNotFoundException gone) {
                continue;
            }
            found.add(a);
        }
        Collections.sort(found, (x, y) -> x.label.compareToIgnoreCase(y.label));
        Log.i("TitaniumNoir", "launcher apps seen " + found.size() + ", packages seen "
                + packages.getInstalledApplications(0).size());
        return found;
    }

    /** Reads the icon saved earlier, if there is one. Quick, so it may be done while the screen is being built. */
    boolean load(App a) { return load(a, level); }

    private boolean load(App a, int at) {
        File file = file(a, at);
        if (!file.exists()) return false;
        Bitmap saved = BitmapFactory.decodeFile(file.getPath());
        if (saved == null) return false;
        a.icon = saved;
        return true;
    }

    /** Gives the app its icon: the saved one, or a new one drawn from the app's own. */
    void draw(App a) {
        int at = level; // the style may be changed while this is being drawn: finish at the one it began with
        if (load(a, at)) return;
        try {
            Drawable own = a.info != null ? a.info.loadIcon(packages) : packages.getActivityIcon(a.name);
            Bitmap made = make(own, at);
            if (at != level) return; // chosen again meanwhile, and this one is no longer wanted
            a.icon = made;
            try (FileOutputStream out = new FileOutputStream(file(a, at))) {
                made.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
        } catch (IOException | PackageManager.NameNotFoundException | RuntimeException failed) {
            Log.w("TitaniumNoir", "icon for " + a.key, failed);
        }
    }

    /** Forgets every saved icon, so all of them are drawn again. */
    void clear() {
        File[] files = folder.listFiles();
        if (files != null) for (File f : files) f.delete();
    }

    /** Forgets saved icons that no installed app uses any more. */
    void prune(List<App> current) {
        Set<String> wanted = new HashSet<>();
        for (App a : current) wanted.add(file(a, level).getName());
        File[] files = folder.listFiles();
        if (files == null) return;
        for (File f : files) if (!wanted.contains(f.getName())) f.delete();
    }

    private File file(App a, int at) {
        return new File(folder, Integer.toHexString(a.key.hashCode()) + "-" + a.updated + "-" + Render.VERSION + "-" + at + ".png");
    }

    private static Bitmap make(Drawable icon, int level) {
        int[] art, front = null;
        if (icon instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable layers = (AdaptiveIconDrawable) icon;
            art = pixels(1.5f, layers.getBackground(), layers.getForeground());
            if (layers.getForeground() != null) front = pixels(1.5f, layers.getForeground());
        } else {
            art = pixels(1f, icon);
        }
        return Bitmap.createBitmap(Render.tile(SIZE, art, front, level), SIZE, SIZE, Bitmap.Config.ARGB_8888);
    }

    /** Draws layers over each other. Two-layer icons only show their middle two thirds, hence 1.5. */
    private static int[] pixels(float scale, Drawable... layers) {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        int full = Math.round(SIZE * scale), off = (SIZE - full) / 2;
        for (Drawable d : layers) {
            if (d == null) continue;
            d.setBounds(off, off, off + full, off + full);
            d.draw(c);
        }
        int[] px = new int[SIZE * SIZE];
        b.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE);
        return px;
    }
}
