package com.arceas.sweep;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.ExifInterface;
import android.media.MediaScannerConnection;
import android.os.Environment;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Duplicate, similar-photo and junk scans, and the tick-and-delete list they share. */
final class FileScans {
    private FileScans() {}

    private static final int DUPLICATES = 0, SIMILAR = 1, JUNK = 2;
    private static final String[] TITLES = {"Duplicate files", "Similar photos", "Junk and large files"};
    private static final int MAX_ROWS = 400;

    /** A group of rows. In duplicate and similar sets the first file is the one to keep. */
    private static final class Section {
        final String name;
        final List<File> files;
        final Map<File, String> details = new HashMap<>();

        Section(String name, List<File> files) {
            this.name = name;
            this.files = files;
        }
    }

    // ---------- scans ----------

    static void duplicates(MainActivity app) {
        app.begin(TITLES[DUPLICATES]);
        if (!ready(app)) return;
        TextView line = app.note("Looking for files…");
        Core.Progress listing = app.progress(line, "Files found:");
        Core.Progress comparing = app.progress(line, "Comparing file");
        File root = Environment.getExternalStorageDirectory();
        app.work(() -> {
            List<Section> out = new ArrayList<>();
            for (List<File> set : Core.duplicates(Core.walk(root, listing), comparing))
                out.add(new Section(null, set));
            return out;
        }, found -> show(app, DUPLICATES, found, true));
    }

    static void similar(MainActivity app) {
        app.begin(TITLES[SIMILAR]);
        if (!ready(app)) return;
        TextView line = app.note("Looking for photos…");
        Core.Progress listing = app.progress(line, "Files found:");
        Core.Progress reading = app.progress(line, "Reading photo");
        File root = Environment.getExternalStorageDirectory();
        app.work(() -> {
            List<File> images = new ArrayList<>();
            for (File f : Core.walk(root, listing)) if (Core.isImage(f)) images.add(f);
            List<Section> out = new ArrayList<>();
            for (List<Core.Photo> set : Core.similar(fingerprints(images, reading))) {
                Section s = new Section(null, new ArrayList<>());
                for (Core.Photo p : set) {
                    s.files.add(p.file);
                    s.details.put(p.file, p.width + "×" + p.height);
                }
                out.add(s);
            }
            return out;
        }, found -> show(app, SIMILAR, found, false));
    }

    static void junk(MainActivity app) {
        app.begin(TITLES[JUNK]);
        if (!ready(app)) return;
        TextView line = app.note("Looking for files…");
        Core.Progress listing = app.progress(line, "Files found:");
        File root = Environment.getExternalStorageDirectory();
        app.work(() -> {
            Map<String, List<File>> by = new LinkedHashMap<>();
            for (String reason : new String[]{Core.INSTALLER, Core.TEMP, Core.PARTIAL, Core.BIG})
                by.put(reason, new ArrayList<>());
            for (File f : Core.walk(root, listing)) {
                String reason = Core.junkReason(f);
                if (reason != null) by.get(reason).add(f);
            }
            List<Section> out = new ArrayList<>();
            for (Map.Entry<String, List<File>> e : by.entrySet()) {
                if (e.getValue().isEmpty()) continue;
                e.getValue().sort((a, b) -> Long.compare(b.length(), a.length()));
                out.add(new Section(e.getKey(), e.getValue()));
            }
            return out;
        }, found -> show(app, JUNK, found, false));
    }

    private static boolean ready(MainActivity app) {
        if (app.canReadFiles()) return true;
        app.note("Sweep needs access to your files to scan them.");
        app.askForFiles();
        return false;
    }

    // ---------- results ----------

    private static void show(MainActivity app, int kind, List<Section> sections, boolean preTick) {
        app.begin(TITLES[kind]);
        if (sections.isEmpty()) {
            app.note(kind == DUPLICATES ? "No duplicate files found."
                    : kind == SIMILAR ? "No similar photos found." : "Nothing to clean.");
            return;
        }
        File root = Environment.getExternalStorageDirectory();
        Map<File, Long> sizes = new HashMap<>();
        long spare = 0;
        for (Section s : sections) {
            for (File f : s.files) sizes.put(f, f.length());
            if (kind == DUPLICATES) spare += Core.wasted(s.files);
        }
        if (kind == DUPLICATES)
            app.note(Core.count(sections.size(), "set") + ", " + Core.size(spare) + " can be freed. The oldest copy "
                    + "of each is marked KEEP. WhatsApp copies and unfamiliar file types are not ticked for you.");
        else if (kind == SIMILAR)
            app.note(Core.count(sections.size(), "set") + ". Similar is not identical, so nothing is ticked. "
                    + "Check the pictures before deleting.");
        else
            app.note("Nothing is ticked for you. Large files may be videos you want.");

        List<CheckBox> boxes = new ArrayList<>();
        List<CheckBox> quick = new ArrayList<>();      // rows the second button ticks
        Button delete = app.button("Delete ticked files", null);
        Button tick = app.button(kind == JUNK ? "Tick installers and temporary files" : "Tick all extra copies", null);
        boolean[] bulk = {false};
        Runnable count = () -> {
            int n = 0;
            long bytes = 0;
            for (CheckBox c : boxes)
                if (c.isChecked()) {
                    n++;
                    bytes += sizes.get((File) c.getTag());
                }
            delete.setText(n == 0 ? "Delete ticked files"
                    : "Delete " + Core.count(n, "file") + " (" + Core.size(bytes) + ")");
        };

        ExecutorService thumbs = Executors.newSingleThreadExecutor();
        int rows = 0;
        for (Section s : sections) {
            if (rows >= MAX_ROWS) {
                app.note("List cut at " + rows + " files. Delete some and the rest will show.");
                break;
            }
            long total = 0;
            for (File f : s.files) total += sizes.get(f);
            app.heading(kind == JUNK ? s.name + " (" + s.files.size() + ", " + Core.size(total) + ")"
                    : kind == SIMILAR ? s.files.size() + " similar photos"
                    : s.files.size() + " copies, " + Core.size(sizes.get(s.files.get(0))) + " each");
            for (int i = 0; i < s.files.size() && (kind != JUNK || rows < MAX_ROWS); i++, rows++) {
                File f = s.files.get(i);
                boolean keep = kind != JUNK && i == 0;
                boolean inApp = Core.inAppFolder(root, f);
                String info = Core.size(sizes.get(f));
                if (keep) info = (kind == SIMILAR ? "BEST · " : "KEEP · ") + info;
                if (s.details.containsKey(f)) info += " · " + s.details.get(f);
                if (Core.chatApp(f) != null) info += " · " + Core.chatApp(f);

                CheckBox c = new CheckBox(app);
                c.setText(app.shortPath(f) + "\n" + info);
                c.setTextSize(13);
                c.setTag(f);
                c.setPadding(app.dp(8), app.dp(6), 0, app.dp(6));
                c.setChecked(preTick && !keep && !inApp && Core.isUserFile(f));
                c.setOnCheckedChangeListener((view, on) -> {
                    if (!bulk[0]) count.run();
                });
                app.add(c);
                boxes.add(c);
                if (kind == JUNK ? !Core.BIG.equals(s.name) : !keep) quick.add(c);
                if (kind == SIMILAR) thumbnail(app, thumbs, c, f);
            }
        }
        thumbs.shutdown();
        count.run();

        tick.setOnClickListener(v -> {
            boolean on = false;
            for (CheckBox c : quick) on |= !c.isChecked();
            bulk[0] = true;
            for (CheckBox c : quick) c.setChecked(on);
            bulk[0] = false;
            count.run();
        });

        delete.setOnClickListener(v -> {
            Set<File> picked = new LinkedHashSet<>();
            long bytes = 0;
            int inApps = 0;
            for (CheckBox c : boxes) {
                if (!c.isChecked()) continue;
                File f = (File) c.getTag();
                picked.add(f);
                bytes += sizes.get(f);
                if (Core.inAppFolder(root, f)) inApps++;
            }
            if (picked.isEmpty()) {
                app.toast("Tick some files first");
                return;
            }
            String message = Core.size(bytes) + " will be removed permanently. This cannot be undone.";
            if (kind != JUNK) {
                int emptied = 0;
                for (Section s : sections) if (picked.containsAll(s.files)) emptied++;
                if (emptied > 0)
                    message += "\n\nEvery copy in " + Core.count(emptied, "set") + " is ticked, so none will be left.";
            }
            if (inApps > 0)
                message += "\n\n" + Core.count(inApps, "file") + " in WhatsApp or another app's folder "
                        + "will disappear from the chat there.";
            new AlertDialog.Builder(app)
                    .setTitle("Delete " + Core.count(picked.size(), "file") + "?")
                    .setMessage(message)
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete", (d, w) -> {
                        delete.setEnabled(false);
                        app.work(() -> remove(app, picked), gone -> {
                            int failed = picked.size() - gone.size();
                            app.toast("Deleted " + Core.count(gone.size(), "file")
                                    + (failed > 0 ? ", " + failed + " failed" : ""));
                            for (Section s : sections) s.files.removeAll(gone);
                            sections.removeIf(s -> s.files.size() < (kind == JUNK ? 1 : 2));
                            show(app, kind, sections, false);   // no rescan, nothing re-ticked
                        });
                    }).show();
        });
    }

    private static Set<File> remove(MainActivity app, Set<File> files) {
        Set<File> gone = new HashSet<>();
        List<String> paths = new ArrayList<>();
        for (File f : files)
            if (f.delete()) {
                gone.add(f);
                paths.add(f.getPath());
            }
        if (!paths.isEmpty())    // keeps the gallery in step
            MediaScannerConnection.scanFile(app.getApplicationContext(), paths.toArray(new String[0]), null, null);
        return gone;
    }

    // ---------- pictures ----------

    private static List<Core.Photo> fingerprints(List<File> images, Core.Progress progress) {
        ExecutorService pool = Executors.newFixedThreadPool(
                Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)));
        List<Future<Core.Photo>> jobs = new ArrayList<>();
        for (File f : images) jobs.add(pool.submit(() -> photo(f)));
        List<Core.Photo> out = new ArrayList<>();
        int done = 0;
        for (Future<Core.Photo> job : jobs) {
            if (!progress.on(++done, jobs.size())) break;
            try {
                Core.Photo p = job.get();
                if (p != null) out.add(p);
            } catch (InterruptedException | ExecutionException ignored) {
                // a picture that cannot be read is simply not compared
            }
        }
        pool.shutdownNow();
        return out;
    }

    private static Core.Photo photo(File f) {
        try {
            BitmapFactory.Options o = bounds(f);
            if (o.outWidth < 100 || o.outHeight < 100) return null;     // icons and stickers
            int degrees = turn(f);
            Bitmap b = load(f, 128, degrees);
            if (b == null) return null;
            int w = b.getWidth(), h = b.getHeight();
            int[] px = new int[w * h];
            b.getPixels(px, 0, w, 0, 0, w, h);
            long[] print = Core.fingerprint(px, w, h);
            boolean sideways = degrees % 180 != 0;
            return print == null ? null : new Core.Photo(f, print,
                    sideways ? o.outHeight : o.outWidth, sideways ? o.outWidth : o.outHeight);
        } catch (RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    private static void thumbnail(MainActivity app, ExecutorService pool, CheckBox box, File f) {
        int visit = app.visit();
        int max = app.dp(64);
        pool.execute(() -> {
            if (visit != app.visit()) return;
            try {
                Bitmap full = load(f, max, turn(f));
                if (full == null) return;
                float scale = Math.min((float) max / full.getWidth(), (float) max / full.getHeight());
                Bitmap small = Bitmap.createScaledBitmap(full, Math.max(1, Math.round(full.getWidth() * scale)),
                        Math.max(1, Math.round(full.getHeight() * scale)), true);
                app.runOnUiThread(() -> {
                    Drawable d = new BitmapDrawable(app.getResources(), small);
                    d.setBounds(0, 0, small.getWidth(), small.getHeight());
                    box.setCompoundDrawablesRelative(null, null, d, null);
                });
            } catch (RuntimeException | OutOfMemoryError ignored) {
                // the row still shows the path and size
            }
        });
    }

    private static BitmapFactory.Options bounds(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        return o;
    }

    /** Decodes no bigger than needed and turns the picture the right way up. */
    private static Bitmap load(File f, int minSide, int degrees) {
        BitmapFactory.Options o = bounds(f);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        o.inSampleSize = 1;
        while (Math.min(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= minSide) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
        if (b == null || degrees == 0) return b;
        Matrix m = new Matrix();
        m.postRotate(degrees);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    private static int turn(File f) {
        try {
            int o = new ExifInterface(f.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
            return o == ExifInterface.ORIENTATION_ROTATE_90 ? 90
                    : o == ExifInterface.ORIENTATION_ROTATE_180 ? 180
                    : o == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
        } catch (IOException e) {
            return 0;
        }
    }
}
