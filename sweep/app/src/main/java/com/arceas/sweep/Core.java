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
    private static final int HEAD = 64 * 1024;
    private static final int CLOSE = 20; // of 256 bits

    public static final String INSTALLER = "Installer files", TEMP = "Temporary and log files",
            PARTIAL = "Unfinished downloads", BIG = "Large files";

    /** Progress report; return false to stop early. */
    public interface Progress { boolean on(int done, int total); }

    private static final Set<String> IMAGES = words("jpg jpeg png webp heic heif");
    private static final Set<String> VIDEOS = words("mp4 mkv mov 3gp webm");
    private static final Set<String> INSTALLERS = words("apk apks xapk apkm");
    private static final Set<String> DOCS = words("gif mp3 m4a aac opus ogg amr wav pdf doc docx xls xlsx ppt pptx txt zip rar");

    private static Set<String> words(String s) { return new HashSet<>(Arrays.asList(s.split(" "))); }

    public static String ext(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        return dot < 0 ? "" : n.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public static boolean isImage(File f) { return IMAGES.contains(ext(f)); }
    public static boolean isVideo(File f) { return VIDEOS.contains(ext(f)); }
    public static boolean isInstaller(File f) { return INSTALLERS.contains(ext(f)); }

    /** Photos, videos, audio, documents, archives and installers: files a person recognises. */
    public static boolean isUserFile(File f) {
        return isImage(f) || isVideo(f) || isInstaller(f) || DOCS.contains(ext(f));
    }

    /** True for files inside an app's shared folder, such as WhatsApp media. */
    public static boolean inAppFolder(File root, File f) {
        return f.getPath().startsWith(new File(root, "Android").getPath() + File.separator);
    }

    /** The chat app a file arrived through, or null. */
    public static String chatApp(File f) {
        String p = f.getPath();
        if (p.contains("com.whatsapp") || p.contains("/WhatsApp")) return "WhatsApp";
        if (p.contains("org.telegram") || p.contains("/Telegram")) return "Telegram";
        return null;
    }

    /**
     * Files under root. Skips hidden entries, symlinks and the private Android/data and
     * Android/obb trees. Inside Android/ (where WhatsApp keeps media) only photos, videos,
     * audio, documents and installers are returned, never chat databases or backups.
     */
    public static List<File> walk(File root, Progress progress) {
        List<File> out = new ArrayList<>();
        Deque<File> todo = new ArrayDeque<>();
        todo.push(root);
        File data = new File(root, "Android/data"), obb = new File(root, "Android/obb");
        while (!todo.isEmpty()) {
            File[] kids = todo.pop().listFiles();
            if (kids == null) continue;
            for (File f : kids) {
                if (f.getName().startsWith(".") || Files.isSymbolicLink(f.toPath())
                        || f.equals(data) || f.equals(obb)) continue;
                if (f.isDirectory()) todo.push(f);
                else if (f.isFile() && (!inAppFolder(root, f) || isUserFile(f))) out.add(f);
            }
            if (progress != null && !progress.on(out.size(), 0)) break;
        }
        return out;
    }

    private static String hex(File f, long limit) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (long left = limit; left > 0; ) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                if (n < 0) break;
                md.update(buf, 0, n);
                left -= n;
            }
            StringBuilder s = new StringBuilder();
            for (byte b : md.digest()) s.append(String.format(Locale.US, "%02x", b & 255));
            return s.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String sha256(File f) throws IOException { return hex(f, Long.MAX_VALUE); }

    private interface Key { String of(File f) throws IOException; }

    /** Splits each group by a key and keeps only the parts with two or more files. */
    private static List<List<File>> split(List<List<File>> groups, Key key, Progress progress) {
        int total = 0, done = 0;
        for (List<File> g : groups) total += g.size();
        List<List<File>> out = new ArrayList<>();
        for (List<File> g : groups) {
            Map<String, List<File>> by = new LinkedHashMap<>();
            for (File f : g) {
                if (progress != null && !progress.on(++done, total)) return new ArrayList<>();
                try {
                    String k = key.of(f);
                    if (k != null) by.computeIfAbsent(k, x -> new ArrayList<>()).add(f);
                } catch (IOException ignored) {
                    // unreadable files are never offered for deletion
                }
            }
            for (List<File> part : by.values()) if (part.size() > 1) out.add(part);
        }
        return out;
    }

    /** Groups of byte-identical files; the oldest is first in each group (the one to keep). */
    public static List<List<File>> duplicates(List<File> files, Progress progress) {
        List<List<File>> g = split(Collections.singletonList(files),
                f -> f.length() > 0 ? String.valueOf(f.length()) : null, null);
        g = split(g, f -> hex(f, HEAD), progress);   // cheap first pass
        g = split(g, Core::sha256, progress);        // confirm on the whole file
        for (List<File> group : g)
            group.sort(Comparator.comparingLong(File::lastModified)
                    .thenComparingInt((File f) -> f.getPath().length())
                    .thenComparing(File::getPath));
        g.sort((a, b) -> Long.compare(wasted(b), wasted(a)));
        return g;
    }

    public static long wasted(List<File> group) {
        return group.get(0).length() * (group.size() - 1);
    }

    /** Why a file looks removable, or null if it does not. */
    public static String junkReason(File f) {
        String e = ext(f);
        if (isInstaller(f)) return INSTALLER;
        if (e.equals("tmp") || e.equals("temp") || e.equals("log")) return TEMP;
        if (e.equals("crdownload") || e.equals("part")) return PARTIAL;
        return f.length() >= LARGE ? BIG : null;
    }

    // ---------- similar photos ----------

    public static final class Photo {
        public final File file;
        public final long[] print;
        public final int width, height;
        private final long size, time;

        public Photo(File file, long[] print, int width, int height) {
            this.file = file;
            this.print = print;
            this.width = width;
            this.height = height;
            this.size = file.length();
            this.time = file.lastModified();
        }
    }

    /** 256-bit difference hash of a picture, or null if it is too plain to compare safely. */
    public static long[] fingerprint(int[] argb, int w, int h) {
        if (w < 17 || h < 16) return null;
        int[] grid = new int[17 * 16];
        int min = 255, max = 0;
        for (int gy = 0; gy < 16; gy++) {
            int y0 = gy * h / 16, y1 = (gy + 1) * h / 16;
            for (int gx = 0; gx < 17; gx++) {
                int x0 = gx * w / 17, x1 = (gx + 1) * w / 17;
                long sum = 0;
                for (int y = y0; y < y1; y++)
                    for (int x = x0; x < x1; x++) {
                        int p = argb[y * w + x];
                        sum += (299 * ((p >> 16) & 255) + 587 * ((p >> 8) & 255) + 114 * (p & 255)) / 1000;
                    }
                int v = (int) (sum / ((x1 - x0) * (y1 - y0)));
                grid[gy * 17 + gx] = v;
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
        }
        long[] bits = new long[4];
        int set = 0, n = 0;
        for (int y = 0; y < 16; y++)
            for (int x = 0; x < 16; x++, n++)
                if (grid[y * 17 + x] > grid[y * 17 + x + 1]) {
                    bits[n / 64] |= 1L << (n % 64);
                    set++;
                }
        return max - min < 24 || set < 24 || set > 232 ? null : bits;
    }

    public static int distance(long[] a, long[] b) {
        int d = 0;
        for (int i = 0; i < a.length; i++) d += Long.bitCount(a[i] ^ b[i]);
        return d;
    }

    /** Groups of look-alike photos; the best one (most pixels, then biggest, then oldest) is first. */
    public static List<List<Photo>> similar(List<Photo> photos) {
        List<Photo> sorted = new ArrayList<>(photos);
        sorted.sort((a, b) -> {
            int c = Long.compare((long) b.width * b.height, (long) a.width * a.height);
            if (c == 0) c = Long.compare(b.size, a.size);
            if (c == 0) c = Long.compare(a.time, b.time);
            return c != 0 ? c : a.file.getPath().compareTo(b.file.getPath());
        });
        List<List<Photo>> groups = new ArrayList<>();
        for (Photo p : sorted) {
            List<Photo> home = null;
            for (List<Photo> g : groups) {
                Photo head = g.get(0);
                double x = (double) head.width / head.height, y = (double) p.width / p.height;
                if (distance(head.print, p.print) <= CLOSE && Math.abs(x - y) / x < 0.03) {
                    home = g;
                    break;
                }
            }
            if (home == null) groups.add(home = new ArrayList<>());
            home.add(p);
        }
        groups.removeIf(g -> g.size() < 2);
        return groups;
    }

    // ---------- app check ----------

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

    // ---------- text ----------

    public static String size(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(Locale.US, "%.1f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", b / 1048576.0);
        return String.format(Locale.US, "%.2f GB", b / 1073741824.0);
    }

    public static String count(int n, String word) { return n + " " + word + (n == 1 ? "" : "s"); }

    /** Months from a "yyyy-MM-dd" security patch date to year/month (1-12), or -1 if unreadable. */
    public static int monthsOld(String patch, int year, int month) {
        if (patch == null || !patch.matches("\\d{4}-\\d{2}-\\d{2}")) return -1;
        int y = Integer.parseInt(patch.substring(0, 4)), m = Integer.parseInt(patch.substring(5, 7));
        return Math.max(0, (year - y) * 12 + month - m);
    }

    public static String timeout(long ms) {
        if (ms >= 24 * 3600 * 1000L) return "Never";
        long s = ms / 1000;
        return s < 60 ? count((int) s, "second") : count((int) (s / 60), "minute");
    }
}
