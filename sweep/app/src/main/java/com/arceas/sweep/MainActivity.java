package com.arceas.sweep;

import android.Manifest;
import android.app.*;
import android.app.admin.DevicePolicyManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.*;
import android.content.pm.*;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {
    private LinearLayout page;
    private int screen;        // 0 = home
    private int generation;    // drops results of a scan the user has left

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(16), dp(16), dp(32));
        scroll.addView(page);
        setContentView(scroll);
        home();
    }

    @Override protected void onResume() {
        super.onResume();
        if (screen == 3) battery();   // refresh after returning from Settings
    }

    @Override public void onBackPressed() {
        if (screen != 0) home(); else super.onBackPressed();
    }

    // ---------- screens ----------

    private void home() {
        start(0, "Sweep");
        card("Duplicate files", "Find identical copies and free space", v -> files(true));
        card("Junk and large files", "Installers, temp files, files over 100 MB", v -> files(false));
        card("Security check", "Apps with risky access or from outside a store", v -> security());
        card("Battery and speed", "Health, memory, storage and unused apps", v -> battery());
    }

    private boolean canReadFiles() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void files(boolean dupes) {
        start(dupes ? 1 : 4, dupes ? "Duplicate files" : "Junk and large files");
        if (!canReadFiles()) {
            note("Sweep needs access to your files. Allow it, then come back and open this again.");
            button("Allow file access", v -> {
                if (Build.VERSION.SDK_INT >= 30)
                    open(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, self()));
                else requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
            });
            return;
        }
        note("Scanning… large libraries can take a few minutes.");
        int mine = generation;
        new Thread(() -> {
            List<File> all = Core.walk(Environment.getExternalStorageDirectory());
            List<List<File>> groups = new ArrayList<>();
            List<File> junk = new ArrayList<>();
            if (dupes) groups = Core.duplicates(all);
            else {
                for (File f : all) if (Core.junkReason(f) != null) junk.add(f);
                junk.sort((a, b) -> Long.compare(b.length(), a.length()));
            }
            List<List<File>> g = groups;
            runOnUiThread(() -> {
                if (mine != generation) return;
                if (dupes) showDupes(g); else showJunk(junk);
            });
        }).start();
    }

    private void showDupes(List<List<File>> groups) {
        start(1, "Duplicate files");
        if (groups.isEmpty()) { note("No duplicate files found."); return; }
        long total = 0;
        for (List<File> g : groups) total += Core.wasted(g);
        note(groups.size() + " sets, " + Core.size(total) + " can be freed. The oldest copy of each is kept.");
        List<CheckBox> boxes = new ArrayList<>();
        deleteButton(boxes, () -> files(true));
        int shown = 0;
        for (List<File> g : groups) {
            if (shown++ == 200) { note("Showing the 200 biggest sets. Delete these and scan again."); break; }
            text("Keep: " + shortPath(g.get(0)), 13, Color.LTGRAY);
            for (File f : g.subList(1, g.size())) boxes.add(box(f, "Copy", true));
        }
    }

    private void showJunk(List<File> junk) {
        start(4, "Junk and large files");
        if (junk.isEmpty()) { note("Nothing to clean."); return; }
        note("Nothing is ticked for you. Check each file before deleting.");
        List<CheckBox> boxes = new ArrayList<>();
        deleteButton(boxes, () -> files(false));
        for (File f : junk.subList(0, Math.min(300, junk.size())))
            boxes.add(box(f, Core.junkReason(f), false));
    }

    private CheckBox box(File f, String why, boolean ticked) {
        CheckBox c = new CheckBox(this);
        c.setText(shortPath(f) + "\n" + why + " · " + Core.size(f.length()));
        c.setTextSize(13);
        c.setChecked(ticked);
        c.setTag(f);
        c.setPadding(dp(8), dp(8), 0, dp(8));
        page.addView(c);
        return c;
    }

    private void deleteButton(List<CheckBox> boxes, Runnable after) {
        button("Delete ticked files", v -> {
            List<File> picked = new ArrayList<>();
            long bytes = 0;
            for (CheckBox c : boxes)
                if (c.isChecked()) { File f = (File) c.getTag(); picked.add(f); bytes += f.length(); }
            if (picked.isEmpty()) { toast("Tick some files first"); return; }
            new AlertDialog.Builder(this)
                    .setTitle("Delete " + picked.size() + " files?")
                    .setMessage(Core.size(bytes) + " will be removed permanently. This cannot be undone.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete", (d, w) -> {
                        int failed = 0;
                        for (File f : picked) if (!f.delete()) failed++;
                        toast("Deleted " + (picked.size() - failed) + (failed > 0 ? ", " + failed + " failed" : ""));
                        after.run();
                    }).show();
        });
    }

    private void security() {
        start(2, "Security check");
        note("This flags apps worth a look. It is not a virus database, and a flag does not mean malware. Also run Play Protect.");
        button("Open Play Protect", v -> open(new Intent("com.google.android.gms.settings.VERIFY_APPS_SETTINGS")
                .setPackage("com.google.android.gms")));
        PackageManager pm = getPackageManager();
        String access = String.valueOf(Settings.Secure.getString(getContentResolver(), "enabled_accessibility_services"));
        String listeners = String.valueOf(Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners"));
        List<ComponentName> admins = ((DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE)).getActiveAdmins();
        Set<String> adminPackages = new HashSet<>();
        if (admins != null) for (ComponentName c : admins) adminPackages.add(c.getPackageName());

        List<Object[]> flagged = new ArrayList<>();
        int checked = 0;
        for (ApplicationInfo a : userApps()) {
            checked++;
            Core.Traits t = new Core.Traits();
            String from = installer(a.packageName);
            t.fromStore = from != null && Arrays.asList("com.android.vending", "com.sec.android.app.samsungapps",
                    "com.xiaomi.mipicks", "com.xiaomi.market", "com.heytap.market", "com.oppo.market",
                    "com.bbk.appstore", "com.vivo.appstore", "com.amazon.venezia", "com.huawei.appmarket").contains(from);
            t.accessibility = access.contains(a.packageName + "/");
            t.notificationAccess = listeners.contains(a.packageName + "/");
            t.deviceAdmin = adminPackages.contains(a.packageName);
            t.sms = granted(a.packageName, Manifest.permission.READ_SMS) || granted(a.packageName, Manifest.permission.SEND_SMS);
            t.oldTarget = a.targetSdkVersion < 26;
            try {
                String[] asked = pm.getPackageInfo(a.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions;
                if (asked != null) {
                    List<String> list = Arrays.asList(asked);
                    t.overlay = list.contains(Manifest.permission.SYSTEM_ALERT_WINDOW);
                    t.installs = list.contains(Manifest.permission.REQUEST_INSTALL_PACKAGES);
                }
            } catch (PackageManager.NameNotFoundException ignored) { }
            if (Core.level(t) > 0) flagged.add(new Object[]{Core.level(t), a, Core.reasons(t)});
        }
        flagged.sort((x, y) -> (int) y[0] - (int) x[0]);
        note(checked + " installed apps checked, " + flagged.size() + " flagged. Tap one to manage or uninstall it.");
        for (Object[] row : flagged) {
            ApplicationInfo a = (ApplicationInfo) row[1];
            @SuppressWarnings("unchecked") List<String> why = (List<String>) row[2];
            String tag = (int) row[0] == 2 ? "CHECK NOW" : "Review";
            card(tag + " · " + pm.getApplicationLabel(a), String.join("\n", why), v -> appPage(a.packageName));
        }
    }

    private void battery() {
        start(3, "Battery and speed");
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b != null) {
            int pct = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            float temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
            int h = b.getIntExtra(BatteryManager.EXTRA_HEALTH, 1);
            String health = h == BatteryManager.BATTERY_HEALTH_GOOD ? "Good"
                    : h == BatteryManager.BATTERY_HEALTH_OVERHEAT ? "Overheating"
                    : h == BatteryManager.BATTERY_HEALTH_DEAD ? "Dead" : "Not reported";
            card("Battery " + pct + "%", "Health: " + health + "\nTemperature: " + temp + " °C"
                    + (temp >= 40 ? " (hot: unplug and take the case off)" : ""), null);
        }
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(m);
        StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
        card("Memory", Core.size(m.availMem) + " free of " + Core.size(m.totalMem), null);
        card("Storage", Core.size(fs.getAvailableBytes()) + " free of " + Core.size(fs.getTotalBytes())
                + (fs.getAvailableBytes() < fs.getTotalBytes() / 10 ? "\nUnder 10% free can slow the phone down" : ""), null);

        text("Settings that matter", 18, Color.WHITE);
        int timeout = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 0) / 1000;
        card("Screen timeout: " + timeout + " s", timeout > 60 ? "Set 30 s to save battery" : "Looks fine",
                v -> open(new Intent(Settings.ACTION_DISPLAY_SETTINGS)));
        boolean saver = ((PowerManager) getSystemService(POWER_SERVICE)).isPowerSaveMode();
        card("Battery saver: " + (saver ? "on" : "off"), "Tap to change",
                v -> open(new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)));
        card("Battery use by app", "See what is draining it", v -> open(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY)));

        text("Apps not opened in 30 days", 18, Color.WHITE);
        AppOpsManager ops = (AppOpsManager) getSystemService(APP_OPS_SERVICE);
        @SuppressWarnings("deprecation")
        int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), getPackageName());
        if (mode != AppOpsManager.MODE_ALLOWED) {
            button("Allow usage access", v -> open(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
            return;
        }
        long now = System.currentTimeMillis(), month = TimeUnit.DAYS.toMillis(30);
        Map<String, UsageStats> used = ((UsageStatsManager) getSystemService(USAGE_STATS_SERVICE))
                .queryAndAggregateUsageStats(now - month, now);
        int idle = 0;
        for (ApplicationInfo a : userApps()) {
            UsageStats u = used.get(a.packageName);
            if (u != null && u.getLastTimeUsed() > now - month) continue;
            try {
                if (getPackageManager().getPackageInfo(a.packageName, 0).firstInstallTime > now - month) continue;
            } catch (PackageManager.NameNotFoundException e) { continue; }
            idle++;
            card(String.valueOf(getPackageManager().getApplicationLabel(a)), "Tap to uninstall or restrict",
                    v -> appPage(a.packageName));
        }
        if (idle == 0) note("None found.");
    }

    // ---------- helpers ----------

    private List<ApplicationInfo> userApps() {
        List<ApplicationInfo> out = new ArrayList<>();
        for (ApplicationInfo a : getPackageManager().getInstalledApplications(0))
            if ((a.flags & ApplicationInfo.FLAG_SYSTEM) == 0 && !a.packageName.equals(getPackageName())) out.add(a);
        return out;
    }

    @SuppressWarnings("deprecation")
    private String installer(String pkg) {
        try {
            if (Build.VERSION.SDK_INT >= 30)
                return getPackageManager().getInstallSourceInfo(pkg).getInstallingPackageName();
            return getPackageManager().getInstallerPackageName(pkg);
        } catch (Exception e) { return null; }
    }

    private boolean granted(String pkg, String permission) {
        return getPackageManager().checkPermission(permission, pkg) == PackageManager.PERMISSION_GRANTED;
    }

    private Uri self() { return Uri.parse("package:" + getPackageName()); }

    private void appPage(String pkg) {
        open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
    }

    private void open(Intent i) {
        try { startActivity(i); }
        catch (Exception e) { toast("Not available on this phone. Open it from Settings."); }
    }

    private String shortPath(File f) {
        String root = Environment.getExternalStorageDirectory().getPath() + "/";
        return f.getPath().replace(root, "");
    }

    private void start(int which, String title) {
        screen = which;
        generation++;
        page.removeAllViews();
        text(title, 28, Color.WHITE);
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setPadding(0, dp(8), 0, dp(8));
        page.addView(t);
        return t;
    }

    private void note(String s) { text(s, 14, Color.GRAY); }

    private void button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        page.addView(b);
    }

    private void card(String title, String body, View.OnClickListener l) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF121212);
        bg.setStroke(dp(1), 0xFF2E2E2E);
        bg.setCornerRadius(dp(14));
        c.setBackground(bg);
        TextView h = new TextView(this);
        h.setText(title);
        h.setTextSize(17);
        h.setTextColor(Color.WHITE);
        TextView s = new TextView(this);
        s.setText(body);
        s.setTextSize(13);
        s.setTextColor(Color.GRAY);
        c.addView(h);
        c.addView(s);
        if (l != null) c.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(10);
        page.addView(c, p);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
