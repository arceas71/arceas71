package com.arceas.sweep;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Home screen plus the plain helpers every screen uses. */
public class MainActivity extends Activity {
    static final int CLEAR_CACHE = 2;

    private ScrollView scroll;
    private LinearLayout page;
    private Runnable screen;               // redraws the current screen; null on home
    private boolean refreshOnReturn;
    private volatile int generation;       // changes whenever the page is replaced

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        scroll = new ScrollView(this);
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
        if (refreshOnReturn && screen != null) {
            refreshOnReturn = false;
            screen.run();
        }
    }

    @Override protected void onDestroy() {
        generation++;                      // stops any running scan
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (screen != null) home(); else super.onBackPressed();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request != CLEAR_CACHE) return;
        toast(result == RESULT_OK ? "Cache cleared" : "Cache was not cleared");
        if (screen != null) screen.run();
    }

    private void home() {
        screen = null;
        begin("Sweep");
        card("Duplicate files", "Identical copies, including WhatsApp media", v -> go(() -> FileScans.duplicates(this)));
        card("Similar photos", "Resized, re-sent and burst shots", v -> go(() -> FileScans.similar(this)));
        card("Junk and large files", "Installers, temp files, files over 100 MB", v -> go(() -> FileScans.junk(this)));
        card("Security check", "Phone settings, risky apps and APK files", v -> go(() -> Checks.security(this)));
        card("Virus scan", "Check apps and APK files against 70 antivirus engines", v -> go(() -> VirusScan.open(this)));
        card("Apps and cache", "Clear cache, find big and unused apps", v -> go(() -> Checks.apps(this)));
        card("Battery and speed", "Battery health, memory and settings that drain it", v -> go(() -> Checks.battery(this)));
    }

    private void go(Runnable draw) {
        screen = draw;
        draw.run();
    }

    void redraw() {
        if (screen != null) screen.run();
    }

    /** Identifies the page on screen, so late background results can be dropped. */
    int visit() { return generation; }

    // ---------- background work ----------

    /** Runs job off the main thread; done is skipped if the user has moved to another screen. */
    <T> void work(Supplier<T> job, Consumer<T> done) {
        int mine = generation;
        new Thread(() -> {
            T result = job.get();
            runOnUiThread(() -> {
                if (mine == generation && !isDestroyed()) done.accept(result);
            });
        }).start();
    }

    /** Updates a status line from a scan thread, and cancels the scan once the screen is left. */
    Core.Progress progress(TextView line, String verb) {
        int mine = generation;
        long[] last = {0};
        return (done, total) -> {
            long now = SystemClock.elapsedRealtime();
            if (now - last[0] > 500) {
                last[0] = now;
                String s = verb + " " + done + (total > 0 ? " of " + total : "");
                runOnUiThread(() -> line.setText(s));
            }
            return mine == generation;
        };
    }

    // ---------- files and other apps ----------

    boolean canReadFiles() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    void askForFiles() {
        button("Allow file access", v -> {
            if (Build.VERSION.SDK_INT >= 30) {
                leave(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, packageUri(getPackageName())));
            } else {
                refreshOnReturn = true;
                requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
            }
        });
    }

    /** Opens a settings page or system dialog and redraws this screen on return. */
    void leave(Intent i) {
        if (launch(i)) refreshOnReturn = true;
    }

    /** Opens something outside the app, leaving this screen as it is. */
    boolean launch(Intent i) {
        try {
            startActivity(i);
            return true;
        } catch (Exception e) {
            toast("Not available on this phone. Open it from Settings.");
            return false;
        }
    }

    void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            toast("No browser found");
        }
    }

    SharedPreferences prefs() { return getSharedPreferences("sweep", MODE_PRIVATE); }

    /** True only in a debug build, which is the only one that accepts test settings. */
    boolean debuggable() { return (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0; }

    void keepScreenOn(boolean on) {
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    static Uri packageUri(String pkg) { return Uri.parse("package:" + pkg); }

    String shortPath(File f) {
        return f.getPath().replace(Environment.getExternalStorageDirectory().getPath() + "/", "");
    }

    /** Looks a file up on VirusTotal by its fingerprint. Nothing is uploaded. */
    void virusTotal(File file) {
        toast("Reading the file…");
        work(() -> {
            try {
                return Core.sha256(file);
            } catch (IOException e) {
                return null;
            }
        }, hash -> {
            if (hash == null) {
                toast("Could not read that file");
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("Check on VirusTotal")
                    .setMessage("Your browser opens the VirusTotal report for this fingerprint. Nothing is uploaded.\n\n"
                            + "\"Not found\" means nobody has scanned this file there. It does not mean it is safe.\n\n"
                            + "SHA-256: " + hash)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Open", (d, w) -> openUrl("https://www.virustotal.com/gui/file/" + hash))
                    .show();
        });
    }

    void choose(String title, Map<String, Runnable> options) {
        String[] names = options.keySet().toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(names, (d, which) -> options.get(names[which]).run())
                .show();
    }

    // ---------- widgets ----------

    void begin(String title) {
        generation++;
        keepScreenOn(false);
        page.removeAllViews();
        scroll.scrollTo(0, 0);
        text(title, 28, Color.WHITE);
    }

    TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setPadding(0, dp(8), 0, dp(8));
        page.addView(t);
        return t;
    }

    TextView note(String s) { return text(s, 14, Color.GRAY); }

    void heading(String s) { text(s, 18, Color.WHITE); }

    Button button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        page.addView(b);
        return b;
    }

    void add(View v) { page.addView(v); }

    void card(String title, String body, View.OnClickListener l) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF121212);
        bg.setStroke(dp(1), 0xFF2E2E2E);
        bg.setCornerRadius(dp(12));
        c.setBackground(bg);
        TextView h = new TextView(this);
        h.setText(title);
        h.setTextSize(16);
        h.setTextColor(Color.WHITE);
        TextView s = new TextView(this);
        s.setText(body);
        s.setTextSize(13);
        s.setTextColor(Color.GRAY);
        c.addView(h);
        c.addView(s);
        if (l != null) c.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(8);
        page.addView(c, p);
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
