package in.arceas.titaniumnoir;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The installed apps and their titanium icons, which are kept on disk between starts. */
final class Icons {
    static final class App {
        String key, label;
        ComponentName name;
        boolean system;
        long updated;
        ResolveInfo info;
        volatile Bitmap icon;
    }

    static final int SIZE = 144;

    private final PackageManager packages;
    private final String self;
    private final File folder;

    Icons(Context c) {
        packages = c.getPackageManager();
        self = c.getPackageName();
        folder = new File(c.getCacheDir(), "icons");
        folder.mkdirs();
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

    void draw(App a) {
        File file = file(a);
        Bitmap saved = file.exists() ? BitmapFactory.decodeFile(file.getPath()) : null;
        if (saved != null) {
            a.icon = saved;
            return;
        }
        try {
            Bitmap made = make(a.info.loadIcon(packages));
            a.icon = made;
            try (FileOutputStream out = new FileOutputStream(file)) {
                made.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
        } catch (IOException | RuntimeException failed) {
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
        for (App a : current) wanted.add(file(a).getName());
        File[] files = folder.listFiles();
        if (files == null) return;
        for (File f : files) if (!wanted.contains(f.getName())) f.delete();
    }

    private File file(App a) {
        return new File(folder, Integer.toHexString(a.key.hashCode()) + "-" + a.updated + "-" + Render.VERSION + ".png");
    }

    private static Bitmap make(Drawable icon) {
        int[] art, front = null;
        if (icon instanceof AdaptiveIconDrawable) {
            AdaptiveIconDrawable layers = (AdaptiveIconDrawable) icon;
            art = pixels(1.5f, layers.getBackground(), layers.getForeground());
            if (layers.getForeground() != null) front = pixels(1.5f, layers.getForeground());
        } else {
            art = pixels(1f, icon);
        }
        return Bitmap.createBitmap(Render.tile(SIZE, art, front), SIZE, SIZE, Bitmap.Config.ARGB_8888);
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
