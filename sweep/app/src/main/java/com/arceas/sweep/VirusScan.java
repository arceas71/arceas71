package com.arceas.sweep;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Environment;
import android.provider.Settings;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Checks apps and APK files against VirusTotal, using the person's own free key. */
final class VirusScan {
    private VirusScan() {}

    private static final String KEY = "vtkey", SAVED = "v:";
    private static final long KEEP = 30L * 24 * 3600 * 1000;
    private static final String[] RISK = {"Clean", "Low risk", "Suspicious", "DANGEROUS"};

    // ---------- start screen ----------

    static void open(MainActivity app) {
        app.begin("Virus scan");
        app.note("Checks your apps and APK files against about 70 antivirus engines on VirusTotal. "
                + "Only each file's fingerprint is sent, never the file.");
        String key = app.prefs().getString(KEY, null);
        if (key == null) {
            app.note("You need a free VirusTotal key. Sign up at virustotal.com, open your profile, "
                    + "copy the API key, then tap Paste my key.");
            app.button("Open VirusTotal", v -> app.openUrl("https://www.virustotal.com/gui/my-apikey"));
            app.button("Paste my key", v -> askForKey(app));
            return;
        }
        app.note("Key saved (ends …" + key.substring(Math.max(0, key.length() - 4)) + "). The free key allows "
                + "4 checks a minute, so a scan can take a while: keep Sweep open. Answers are saved for a week.");
        app.button("Scan risky apps and APK files", v -> scan(app, false));
        app.button("Scan all apps too", v -> scan(app, true));
        app.button("Change or remove key", v -> askForKey(app));
    }

    private static void askForKey(MainActivity app) {
        EditText box = new EditText(app);
        box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.setSingleLine();
        box.setHint("Paste your key here");
        LinearLayout frame = new LinearLayout(app);
        frame.setPadding(app.dp(20), app.dp(8), app.dp(20), 0);
        frame.addView(box, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog.Builder dialog = new AlertDialog.Builder(app)
                .setTitle("VirusTotal key")
                .setView(frame)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    String k = box.getText().toString().trim();
                    if (!k.matches("[A-Za-z0-9]{32,128}")) {
                        app.toast("That does not look like a VirusTotal key");
                        return;
                    }
                    app.prefs().edit().putString(KEY, k).apply();
                    app.redraw();
                });
        if (app.prefs().contains(KEY))
            dialog.setNeutralButton("Remove key", (d, w) -> {
                app.prefs().edit().remove(KEY).apply();
                app.redraw();
            });
        dialog.show();
    }

    // ---------- scanning ----------

    private static void scan(MainActivity app, boolean everything) {
        SharedPreferences prefs = app.prefs();
        String key = prefs.getString(KEY, null);
        if (key == null) {
            open(app);
            return;
        }
        boolean test = app.debuggable();   // only a debug build reads the test settings
        String base = test ? prefs.getString("vt_base", VirusTotal.BASE) : VirusTotal.BASE;
        long gap = test ? prefs.getLong("vt_gap", VtScan.GAP) : VtScan.GAP;
        app.begin("Virus scan");
        app.keepScreenOn(true);
        TextView line = app.note("Collecting apps and APK files…");
        int mine = app.visit();
        boolean files = app.canReadFiles();
        Core.Progress listing = app.progress(line, "Files searched:");
        File root = Environment.getExternalStorageDirectory();
        new Thread(() -> {
            forget(prefs);
            List<VtScan.Item> all = new ArrayList<>();
            for (Checks.App a : Checks.riskyFirst(app)) {
                int priority = !a.fromStore ? VtScan.SIDELOADED : a.level > 0 ? VtScan.FLAGGED : VtScan.OTHER_APP;
                all.add(new VtScan.Item(a.label, a.info.packageName, new File(a.info.sourceDir), priority,
                        a.info.packageName));
            }
            if (files) {
                for (File f : Core.walk(root, listing)) {
                    if (!Core.isInstaller(f)) continue;
                    String chat = Core.chatApp(f);
                    all.add(new VtScan.Item(f.getName(), (chat == null ? "" : "In " + chat + " · ") + app.shortPath(f),
                            f, chat == null ? VtScan.OTHER_APK : VtScan.CHAT_APK, f));
                }
            }
            List<VtScan.Item> todo = VtScan.pick(all, everything);
            if (mine != app.visit()) return;

            VtScan.Lookup lookup = hash -> VirusTotal.lookup(base, key, hash, System.currentTimeMillis());
            VtScan.Cache cache = new VtScan.Cache() {
                @Override public VirusTotal.Verdict get(String sha256) {
                    return VirusTotal.Verdict.decode(prefs.getString(SAVED + sha256, null));
                }

                @Override public void put(String sha256, VirusTotal.Verdict verdict) {
                    prefs.edit().putString(SAVED + sha256, verdict.encode()).apply();
                }
            };
            VtScan.Clock clock = new VtScan.Clock() {
                @Override public long now() { return System.currentTimeMillis(); }

                @Override public void sleep(long ms) throws InterruptedException { Thread.sleep(ms); }
            };
            VtScan.Listener screen = new VtScan.Listener() {
                @Override public boolean working(int done, int total, String name, long waitMs) {
                    if (mine != app.visit()) return false;
                    String s = "Checked " + done + " of " + total
                            + (waitMs > 0 ? " · next check in " + (waitMs + 999) / 1000 + " s"
                            : name.isEmpty() ? "" : " · " + name);
                    app.runOnUiThread(() -> line.setText(s));
                    return true;
                }

                @Override public void answered(VtScan.Item it) {
                    if (it.verdict == null || it.verdict.risk() < 1) return;   // findings show up as they arrive
                    app.runOnUiThread(() -> {
                        if (mine == app.visit()) card(app, it);
                    });
                }
            };
            VirusTotal.Problem stopped = VtScan.run(todo, lookup, cache, clock, screen, false, gap);
            app.runOnUiThread(() -> {
                if (mine == app.visit()) show(app, todo, stopped, everything, files);
            });
        }).start();
    }

    /** Answers older than a month are not worth keeping. */
    private static void forget(SharedPreferences prefs) {
        long now = System.currentTimeMillis();
        SharedPreferences.Editor edit = prefs.edit();
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
            if (!e.getKey().startsWith(SAVED)) continue;
            VirusTotal.Verdict v = VirusTotal.Verdict.decode(String.valueOf(e.getValue()));
            if (v == null || now - v.asked > KEEP) edit.remove(e.getKey());
        }
        edit.apply();
    }

    // ---------- results ----------

    private static void show(MainActivity app, List<VtScan.Item> items, VirusTotal.Problem stopped,
                             boolean everything, boolean files) {
        app.begin("Virus scan");
        int[] by = new int[4];
        int unknown = 0, unreadable = 0, left = 0;
        List<VtScan.Item> shown = new ArrayList<>(), clean = new ArrayList<>();
        for (VtScan.Item it : items) {
            if (it.unreadable) {
                unreadable++;
            } else if (it.verdict == null) {
                left++;
            } else if (it.verdict.risk() < 0) {
                unknown++;
                shown.add(it);
            } else {
                by[it.verdict.risk()]++;
                (it.verdict.risk() == 0 ? clean : shown).add(it);
            }
        }
        if (items.isEmpty()) {
            app.note("Nothing to check.");
        } else {
            app.note((items.size() - left - unreadable) + " of " + items.size() + " checked: " + by[3]
                    + " dangerous, " + by[2] + " suspicious, " + by[1] + " low risk, " + by[0] + " clean, "
                    + unknown + " unknown to VirusTotal.");
        }
        if (stopped != null) app.note(explain(stopped));
        if (unreadable > 0) app.note(Core.count(unreadable, "file") + " could not be read.");
        if (unknown > 0)
            app.note("Unknown means VirusTotal has never seen the file. That is common for private or brand-new "
                    + "apps and is not a sign of danger.");
        if (!files) {
            app.note("Allow file access to check APK files too.");
            app.askForFiles();
        }
        app.button("Scan again", v -> scan(app, everything));
        app.button("Change or remove key", v -> askForKey(app));

        shown.sort((a, b) -> order(a) - order(b));
        for (VtScan.Item it : shown) card(app, it);
        if (clean.isEmpty()) return;
        Button more = app.button("Show " + Core.count(clean.size(), "clean file"), null);
        more.setOnClickListener(v -> {
            more.setEnabled(false);
            for (VtScan.Item it : clean) card(app, it);
        });
    }

    private static int order(VtScan.Item it) {
        int risk = it.verdict.risk();
        return risk < 0 ? 3 : 3 - risk;   // dangerous, suspicious, low, then unknown
    }

    private static String explain(VirusTotal.Problem p) {
        switch (p.kind) {
            case VirusTotal.Problem.BAD_KEY:
                return "VirusTotal did not accept your key. Tap Change or remove key and paste it again.";
            case VirusTotal.Problem.QUOTA:
                return "VirusTotal says the limit is used up for now. Everything checked so far is saved, so scan "
                        + "again in a few minutes. A free key allows 500 checks a day.";
            case VirusTotal.Problem.OFFLINE:
                return "Could not reach VirusTotal. Check your internet connection and scan again. "
                        + "Everything checked so far is saved.";
            default:
                return "VirusTotal had a problem. Scan again later. Everything checked so far is saved.";
        }
    }

    private static void card(MainActivity app, VtScan.Item it) {
        VirusTotal.Verdict v = it.verdict;
        String title, body;
        if (!v.known) {
            title = "Unknown";
            body = "VirusTotal has never seen this file";
        } else {
            title = RISK[v.risk()];
            body = v.flags() + " of " + v.engines + " engines flag this" + (v.label.isEmpty() ? "" : "\n" + v.label);
        }
        app.card(title + " · " + it.name, body + "\n" + it.where, x -> menu(app, it));
    }

    private static void menu(MainActivity app, VtScan.Item it) {
        Map<String, Runnable> options = new LinkedHashMap<>();
        options.put("Open VirusTotal report", () -> app.openUrl("https://www.virustotal.com/gui/file/" + it.sha256));
        if (it.tag instanceof String) {
            String pkg = (String) it.tag;
            options.put("Uninstall", () -> app.launch(new Intent(Intent.ACTION_DELETE, MainActivity.packageUri(pkg))));
            options.put("App settings", () -> app.launch(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    MainActivity.packageUri(pkg))));
        } else {
            File f = (File) it.tag;
            options.put("Delete this file", () -> new AlertDialog.Builder(app)
                    .setTitle("Delete " + f.getName() + "?")
                    .setMessage("This cannot be undone.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete", (d, w) -> app.toast(f.delete() ? "Deleted" : "Could not delete it"))
                    .show());
        }
        app.choose(it.name, options);
    }
}
