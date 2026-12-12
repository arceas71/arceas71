package com.arceas.sweep;

import android.Manifest;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.location.LocationManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.SystemClock;
import android.os.storage.StorageManager;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;
import java.io.File;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Security check, app sizes and cache, battery and speed. */
final class Checks {
    private Checks() {}

    private static final List<String> STORES = Arrays.asList("com.android.vending",
            "com.sec.android.app.samsungapps", "com.xiaomi.mipicks", "com.xiaomi.market", "com.heytap.market",
            "com.oppo.market", "com.bbk.appstore", "com.vivo.appstore", "com.amazon.venezia", "com.huawei.appmarket");

    static final class App {
        ApplicationInfo info;
        String label;
        int level;
        boolean fromStore;
        List<String> reasons;
        long total, cache;
        boolean unused;
    }

    private static final class Report {
        List<App> apps;
        final List<File> installers = new ArrayList<>();
    }

    // ---------- security ----------

    static void security(MainActivity app) {
        app.begin("Security check");
        app.note("Android does not let one app look inside another, so this checks your settings, APK files "
                + "and risky apps. A flag does not mean malware. Use Virus scan on the home screen for a real check.");
        app.button("Open Play Protect", v -> app.leave(
                new Intent("com.google.android.gms.settings.VERIFY_APPS_SETTINGS").setPackage("com.google.android.gms")));
        phone(app);
        TextView line = app.note("Checking apps and APK files…");
        boolean files = app.canReadFiles();
        File root = Environment.getExternalStorageDirectory();
        Core.Progress listing = app.progress(line, "Files searched:");
        app.work(() -> {
            Report r = new Report();
            r.apps = riskyFirst(app);
            if (files) {
                for (File f : Core.walk(root, listing)) if (Core.isInstaller(f)) r.installers.add(f);
                r.installers.sort(Comparator.comparing((File f) -> Core.chatApp(f) == null)
                        .thenComparing(File::getName));
            }
            return r;
        }, r -> showSecurity(app, line, files, r));
    }

    private static void phone(MainActivity app) {
        app.heading("Phone");
        boolean locked = ((KeyguardManager) app.getSystemService(Context.KEYGUARD_SERVICE)).isDeviceSecure();
        app.card("Screen lock: " + (locked ? "on" : "OFF"), locked ? "Good" : "Set a PIN or fingerprint",
                v -> app.leave(new Intent(Settings.ACTION_SECURITY_SETTINGS)));
        boolean usb = Settings.Global.getInt(app.getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1;
        app.card("USB debugging: " + (usb ? "ON" : "off"), usb ? "Turn it off when you are not using it" : "Good",
                v -> app.leave(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)));
        Calendar now = Calendar.getInstance();
        int months = Core.monthsOld(Build.VERSION.SECURITY_PATCH, now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1);
        app.card("Security update: " + (months < 0 ? "unknown" : Build.VERSION.SECURITY_PATCH),
                months > 6 ? months + " months old. Check for a system update." : "Tap to check for updates",
                v -> app.leave(new Intent("android.settings.SYSTEM_UPDATE_SETTINGS")));
    }

    private static void showSecurity(MainActivity app, TextView line, boolean files, Report r) {
        List<App> flagged = new ArrayList<>(), rest = new ArrayList<>();
        for (App a : r.apps) (a.level > 0 ? flagged : rest).add(a);
        line.setText(Core.count(r.apps.size(), "installed app") + " checked, " + flagged.size() + " flagged.");

        app.heading("APK files");
        if (!files) {
            app.note("Allow file access to find APK files on your phone.");
            app.askForFiles();
        } else if (r.installers.isEmpty()) {
            app.note("None found.");
        } else {
            app.note("Never install an APK that someone sent you in a chat. Tap one to check or delete it.");
            for (File f : r.installers) {
                String chat = Core.chatApp(f);
                app.card((chat == null ? "" : "CHECK NOW · ") + f.getName(),
                        (chat == null ? app.shortPath(f) : "In " + chat) + " · " + Core.size(f.length()),
                        v -> apkMenu(app, f));
            }
        }

        app.heading("Apps");
        if (flagged.isEmpty()) app.note("No app stands out.");
        else app.note("Tap an app to check or remove it.");
        for (App a : flagged)
            app.card((a.level == 2 ? "CHECK NOW · " : "Review · ") + a.label, String.join("\n", a.reasons),
                    v -> appMenu(app, a.info));
        if (rest.isEmpty()) return;
        Button more = app.button("Show " + Core.count(rest.size(), "other app"), null);
        more.setOnClickListener(v -> {
            more.setEnabled(false);
            for (App a : rest) app.card(a.label, "Nothing unusual", w -> appMenu(app, a.info));
        });
    }

    static List<App> riskyFirst(MainActivity app) {
        PackageManager pm = app.getPackageManager();
        ContentResolver cr = app.getContentResolver();
        String access = Settings.Secure.getString(cr, "enabled_accessibility_services");
        String listeners = Settings.Secure.getString(cr, "enabled_notification_listeners");
        List<ComponentName> admins =
                ((DevicePolicyManager) app.getSystemService(Context.DEVICE_POLICY_SERVICE)).getActiveAdmins();
        Set<String> adminPackages = new HashSet<>();
        if (admins != null) for (ComponentName c : admins) adminPackages.add(c.getPackageName());

        List<App> out = new ArrayList<>();
        for (ApplicationInfo info : pm.getInstalledApplications(0)) {
            String pkg = info.packageName;
            if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0 || pkg.equals(app.getPackageName())) continue;
            Core.Traits t = new Core.Traits();
            t.fromStore = STORES.contains(String.valueOf(installer(pm, pkg)));
            t.accessibility = listed(access, pkg);
            t.notificationAccess = listed(listeners, pkg);
            t.deviceAdmin = adminPackages.contains(pkg);
            t.sms = pm.checkPermission(Manifest.permission.READ_SMS, pkg) == PackageManager.PERMISSION_GRANTED
                    || pm.checkPermission(Manifest.permission.SEND_SMS, pkg) == PackageManager.PERMISSION_GRANTED;
            t.oldTarget = info.targetSdkVersion < 26;
            try {
                String[] asked = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS).requestedPermissions;
                if (asked != null) {
                    List<String> list = Arrays.asList(asked);
                    t.overlay = list.contains(Manifest.permission.SYSTEM_ALERT_WINDOW);
                    t.installs = list.contains(Manifest.permission.REQUEST_INSTALL_PACKAGES);
                }
            } catch (PackageManager.NameNotFoundException ignored) {
                continue;    // removed while we were looking
            }
            App a = new App();
            a.info = info;
            a.label = String.valueOf(pm.getApplicationLabel(info));
            a.level = Core.level(t);
            a.fromStore = t.fromStore;
            a.reasons = Core.reasons(t);
            out.add(a);
        }
        out.sort((x, y) -> x.level != y.level ? y.level - x.level : x.label.compareToIgnoreCase(y.label));
        return out;
    }

    private static boolean listed(String setting, String pkg) {
        if (setting == null) return false;
        for (String entry : setting.split(":")) if (entry.startsWith(pkg + "/")) return true;
        return false;
    }

    @SuppressWarnings("deprecation")
    private static String installer(PackageManager pm, String pkg) {
        try {
            if (Build.VERSION.SDK_INT >= 30) return pm.getInstallSourceInfo(pkg).getInstallingPackageName();
            return pm.getInstallerPackageName(pkg);
        } catch (Exception e) {
            return null;
        }
    }

    private static void apkMenu(MainActivity app, File f) {
        Map<String, Runnable> options = new LinkedHashMap<>();
        options.put("Check on VirusTotal", () -> app.virusTotal(f));
        options.put("Delete this file", () -> new AlertDialog.Builder(app)
                .setTitle("Delete " + f.getName() + "?")
                .setMessage("This cannot be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, w) -> {
                    app.toast(f.delete() ? "Deleted" : "Could not delete it");
                    app.redraw();
                }).show());
        app.choose(f.getName(), options);
    }

    private static void appMenu(MainActivity app, ApplicationInfo info) {
        Map<String, Runnable> options = new LinkedHashMap<>();
        options.put("Check on VirusTotal", () -> app.virusTotal(new File(info.sourceDir)));
        if ((info.flags & ApplicationInfo.FLAG_SYSTEM) == 0)
            options.put("Uninstall", () -> app.leave(
                    new Intent(Intent.ACTION_DELETE, MainActivity.packageUri(info.packageName))));
        options.put("App settings (cache, permissions)", () -> app.leave(new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS, MainActivity.packageUri(info.packageName))));
        app.choose(String.valueOf(app.getPackageManager().getApplicationLabel(info)), options);
    }

    // ---------- apps and cache ----------

    static void apps(MainActivity app) {
        app.begin("Apps and cache");
        if (Build.VERSION.SDK_INT >= 30) {
            if (app.canReadFiles()) {
                app.button("Clear all apps' cache", v -> {
                    try {
                        app.startActivityForResult(new Intent(StorageManager.ACTION_CLEAR_APP_CACHE),
                                MainActivity.CLEAR_CACHE);
                    } catch (Exception e) {
                        app.toast("Not available on this phone");
                    }
                });
                app.note("Android asks you to confirm. It removes the cache apps keep in shared storage, "
                        + "not your logins or files.");
            } else {
                app.note("Allow file access to clear the cache of all apps at once.");
                app.askForFiles();
            }
        }
        if (!usageAllowed(app)) {
            app.note("Allow usage access to see app sizes and which apps you never open.");
            app.button("Allow usage access", v -> app.leave(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
            return;
        }
        TextView line = app.note("Measuring apps…");
        app.work(() -> measure(app), found -> showApps(app, line, found));
    }

    @SuppressWarnings("deprecation")
    private static boolean usageAllowed(MainActivity app) {
        AppOpsManager ops = (AppOpsManager) app.getSystemService(Context.APP_OPS_SERVICE);
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(),
                app.getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    private static List<App> measure(MainActivity app) {
        PackageManager pm = app.getPackageManager();
        StorageStatsManager stats = (StorageStatsManager) app.getSystemService(Context.STORAGE_STATS_SERVICE);
        long now = System.currentTimeMillis(), month = TimeUnit.DAYS.toMillis(30);
        Map<String, UsageStats> used = ((UsageStatsManager) app.getSystemService(Context.USAGE_STATS_SERVICE))
                .queryAndAggregateUsageStats(now - month, now);
        List<App> out = new ArrayList<>();
        for (ApplicationInfo info : pm.getInstalledApplications(0)) {
            String pkg = info.packageName;
            boolean system = (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            if (pkg.equals(app.getPackageName()) || (system && pm.getLaunchIntentForPackage(pkg) == null)) continue;
            try {
                StorageStats s = stats.queryStatsForPackage(info.storageUuid, pkg, android.os.Process.myUserHandle());
                App a = new App();
                a.info = info;
                a.label = String.valueOf(pm.getApplicationLabel(info));
                a.total = s.getAppBytes() + s.getDataBytes();
                a.cache = s.getCacheBytes();
                UsageStats u = used.get(pkg);
                a.unused = !system && (u == null || u.getLastTimeUsed() < now - month)
                        && pm.getPackageInfo(pkg, 0).firstInstallTime < now - month;
                out.add(a);
            } catch (Exception ignored) {
                // not measurable, leave it out
            }
        }
        return out;
    }

    private static void showApps(MainActivity app, TextView line, List<App> apps) {
        long cache = 0;
        for (App a : apps) cache += a.cache;
        line.setText(Core.count(apps.size(), "app") + " measured, " + Core.size(cache)
                + " of cache. Tap an app to clear its cache or remove it.");

        List<App> unused = new ArrayList<>(apps);
        unused.removeIf(a -> !a.unused);
        unused.sort((x, y) -> Long.compare(y.total, x.total));
        list(app, "Not opened in 30 days", unused, unused.size());

        List<App> cached = new ArrayList<>(apps);
        cached.removeIf(a -> a.cache == 0);
        cached.sort((x, y) -> Long.compare(y.cache, x.cache));
        list(app, "Most cache", cached, 10);

        List<App> largest = new ArrayList<>(apps);
        largest.sort((x, y) -> Long.compare(y.total, x.total));
        list(app, "Largest", largest, 20);
    }

    private static void list(MainActivity app, String title, List<App> apps, int limit) {
        app.heading(title);
        if (apps.isEmpty()) app.note("None.");
        for (App a : apps.subList(0, Math.min(limit, apps.size())))
            app.card(a.label, Core.size(a.total) + " · cache " + Core.size(a.cache), v -> appMenu(app, a.info));
    }

    // ---------- battery and speed ----------

    static void battery(MainActivity app) {
        app.begin("Battery and speed");
        Intent b = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int percent = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100
                    / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            float heat = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
            int h = b.getIntExtra(BatteryManager.EXTRA_HEALTH, 1);
            String health = h == BatteryManager.BATTERY_HEALTH_GOOD ? "Good"
                    : h == BatteryManager.BATTERY_HEALTH_OVERHEAT ? "Overheating"
                    : h == BatteryManager.BATTERY_HEALTH_DEAD ? "Dead" : "Not reported";
            int cycles = b.getIntExtra("android.os.extra.CYCLE_COUNT", 0);   // Android 14+
            app.card("Battery " + percent + "%", "Health: " + health
                    + "\nTemperature: " + heat + " °C" + (heat >= 40 ? " (hot: unplug, take the case off)" : "")
                    + (cycles > 0 ? "\nCharge cycles: " + cycles : ""), null);
        }
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
        app.card("Memory", Core.size(m.availMem) + " free of " + Core.size(m.totalMem), null);
        StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
        app.card("Storage", Core.size(fs.getAvailableBytes()) + " free of " + Core.size(fs.getTotalBytes())
                        + (fs.getAvailableBytes() < fs.getTotalBytes() / 10 ? "\nUnder 10% free slows a phone down" : ""),
                v -> app.leave(new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)));
        long days = SystemClock.elapsedRealtime() / TimeUnit.DAYS.toMillis(1);
        if (days >= 5) app.card("On for " + days + " days", "A restart clears stuck background work", null);

        app.heading("Settings that drain the battery");
        ContentResolver cr = app.getContentResolver();
        long timeout = Settings.System.getInt(cr, Settings.System.SCREEN_OFF_TIMEOUT, 0);
        app.card("Screen timeout: " + Core.timeout(timeout), timeout > 60_000 ? "Set 30 seconds to save battery" : "Good",
                v -> app.leave(new Intent(Settings.ACTION_DISPLAY_SETTINGS)));
        boolean auto = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1;
        app.card("Auto brightness: " + (auto ? "on" : "off"), auto ? "Good" : "Turn it on so the screen dims itself",
                v -> app.leave(new Intent(Settings.ACTION_DISPLAY_SETTINGS)));
        boolean dark = (app.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        app.card("Dark theme: " + (dark ? "on" : "off"), dark ? "Good" : "Saves power on OLED screens",
                v -> app.leave(new Intent(Settings.ACTION_DISPLAY_SETTINGS)));
        LocationManager lm = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
        boolean location = Build.VERSION.SDK_INT >= 28 ? lm.isLocationEnabled()
                : Settings.Secure.getInt(cr, "location_mode", 0) != 0;
        app.card("Location: " + (location ? "on" : "off"), location ? "Turn it off when you do not need it" : "Good",
                v -> app.leave(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)));
        boolean sync = ContentResolver.getMasterSyncAutomatically();
        app.card("Auto-sync: " + (sync ? "on" : "off"), sync ? "Accounts sync in the background" : "Good",
                v -> app.leave(new Intent(Settings.ACTION_SYNC_SETTINGS)));
        boolean saver = ((PowerManager) app.getSystemService(Context.POWER_SERVICE)).isPowerSaveMode();
        app.card("Battery saver: " + (saver ? "on" : "off"), "Tap to change",
                v -> app.leave(new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)));
        app.card("Battery use by app", "See what is draining it",
                v -> app.leave(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY)));
    }
}
