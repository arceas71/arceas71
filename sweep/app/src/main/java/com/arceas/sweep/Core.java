package com.arceas.sweep;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Plain Java logic (no Android classes) so it can be tested on any JVM. */
public final class Core {
    private Core() {}

    public static final long LARGE = 100L * 1024 * 1024;

    /** All files under root. Skips hidden entries, symlinks and the private Android/ tree. */
    public static List<File> walk(File root) {
        List<File> out = new ArrayList<>();
        Deque<File> todo = new ArrayDeque<>();
        todo.push(root);
        File appData = new File(root, "Android");
        while (!todo.isEmpty()) {
            File[] kids = todo.pop().listFiles();
            if (kids == null) continue;
            for (File f : kids) {
                if (f.getName().startsWith(".") || Files.isSymbolicLink(f.toPath()) || f.equals(appData)) continue;
                if (f.isDirectory()) todo.push(f);
                else if (f.isFile()) out.add(f);
            }
        }
        return out;
    }

    static String hash(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
            return Base64.getEncoder().encodeToString(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Groups of byte-identical files; the oldest is first in each group (the one to keep). */
    public static List<List<File>> duplicates(List<File> files) {
        Map<Long, List<File>> bySize = new HashMap<>();
        for (File f : files)
            if (f.length() > 0) bySize.computeIfAbsent(f.length(), k -> new ArrayList<>()).add(f);
        List<List<File>> out = new ArrayList<>();
        for (List<File> same : bySize.values()) {
            if (same.size() < 2) continue;
            Map<String, List<File>> byHash = new HashMap<>();
            for (File f : same) {
                try {
                    byHash.computeIfAbsent(hash(f), k -> new ArrayList<>()).add(f);
                } catch (IOException ignored) {
                    // unreadable files are never offered for deletion
                }
            }
            for (List<File> g : byHash.values()) {
                if (g.size() < 2) continue;
                g.sort(Comparator.comparingLong(File::lastModified)
                        .thenComparingInt((File f) -> f.getPath().length())
                        .thenComparing(File::getPath));
                out.add(g);
            }
        }
        out.sort((a, b) -> Long.compare(wasted(b), wasted(a)));
        return out;
    }

    public static long wasted(List<File> group) {
        return group.get(0).length() * (group.size() - 1);
    }

    /** Why a file looks removable, or null if it does not. */
    public static String junkReason(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (n.endsWith(".apk")) return "Installer file";
        if (n.endsWith(".tmp") || n.endsWith(".temp") || n.endsWith(".log")) return "Temporary or log file";
        if (n.endsWith(".crdownload") || n.endsWith(".part")) return "Unfinished download";
        if (f.length() >= LARGE) return "Large file";
        return null;
    }

    public static final class Traits {
        public boolean fromStore, accessibility, deviceAdmin, notificationAccess, overlay, sms, installs, oldTarget;
    }

    /** Warning signs for one app. These are hints, not proof of malware. */
    public static List<String> reasons(Traits t) {
        List<String> r = new ArrayList<>();
        if (!t.fromStore) r.add("Not installed from an app store");
        if (t.accessibility) r.add("Accessibility on: can read the screen and tap");
        if (t.deviceAdmin) r.add("Device admin: can resist uninstall");
        if (t.notificationAccess) r.add("Reads your notifications (including OTPs)");
        if (t.sms) r.add("Can read or send SMS");
        if (t.overlay) r.add("Can draw over other apps");
        if (t.installs) r.add("Can ask to install other apps");
        if (t.oldTarget) r.add("Built for a very old Android version");
        return r;
    }

    /** 0 = nothing notable, 1 = review, 2 = check now. */
    public static int level(Traits t) {
        int s = 0;
        if (t.accessibility) s += 3;
        if (t.deviceAdmin) s += 3;
        if (t.notificationAccess) s += 2;
        if (t.sms) s += 2;
        if (t.overlay) s += 1;
        if (t.installs) s += 1;
        if (t.oldTarget) s += 2;
        if (!t.fromStore) s = s * 2 + 2;
        return s >= 8 ? 2 : s >= 3 ? 1 : 0;
    }

    public static String size(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.US, "%.1f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", b / 1048576.0);
        return String.format(Locale.US, "%.2f GB", b / 1073741824.0);
    }
}
