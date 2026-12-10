import com.arceas.sweep.Core;
import java.io.File;
import java.nio.file.*;
import java.util.*;

public class CoreTest {
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("ok  " + what);
    }

    static File put(Path dir, String name, String body, long time) throws Exception {
        Path p = dir.resolve(name);
        Files.createDirectories(p.getParent());
        Files.writeString(p, body);
        p.toFile().setLastModified(time);
        return p.toFile();
    }

    /** A smooth synthetic picture; the same seed at any size is the same picture. */
    static int[] picture(int seed, int w, int h, int noise) {
        Random shape = new Random(seed), grain = new Random(seed * 31L + w);
        double[][] wave = new double[5][3];
        for (double[] k : wave) {
            k[0] = shape.nextDouble() * 6 - 3;
            k[1] = shape.nextDouble() * 6 - 3;
            k[2] = shape.nextDouble() * 6.28;
        }
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                double v = 128;
                for (double[] k : wave) v += 24 * Math.sin(6.28 * (k[0] * x / w + k[1] * y / h) + k[2]);
                int g = (int) Math.max(0, Math.min(255, v + (noise == 0 ? 0 : grain.nextInt(2 * noise) - noise)));
                px[y * w + x] = 0xFF000000 | g << 16 | g << 8 | g;
            }
        return px;
    }

    static Core.Photo photo(Path d, String name, int seed, int w, int h) throws Exception {
        File f = put(d, name, name, 1_000_000);
        return new Core.Photo(f, Core.fingerprint(picture(seed, w, h, 3), w, h), w, h);
    }

    public static void main(String[] args) throws Exception {
        Path d = Files.createTempDirectory("sweep");
        File old = put(d, "a/photo.jpg", "same-bytes", 1_000_000);
        put(d, "b/copy.jpg", "same-bytes", 2_000_000);
        put(d, "b/other.jpg", "diff-bytes", 1_000_000);   // same size, different content
        put(d, "e1", "", 1_000_000);
        put(d, "e2", "", 1_000_000);
        put(d, ".thumbnails/photo.jpg", "same-bytes", 1);
        put(d, "a/.nomedia", "same-bytes", 1);
        put(d, "Android/data/x/photo.jpg", "same-bytes", 1);
        put(d, "Android/obb/x/photo.jpg", "same-bytes", 1);
        File wa = put(d, "Android/media/com.whatsapp/WhatsApp/Media/IMG.jpg", "same-bytes", 3_000_000);
        put(d, "Android/media/com.whatsapp/WhatsApp/Databases/msgstore.db.crypt14", "same-bytes", 1);
        Files.createSymbolicLink(d.resolve("link.jpg"), old.toPath());

        List<File> files = Core.walk(d.toFile(), null);
        check(files.size() == 6, "walk skips hidden, private and symlinked entries");
        check(files.contains(wa), "walk includes WhatsApp media");
        check(files.stream().noneMatch(f -> f.getName().startsWith("msgstore")), "walk never returns chat databases");
        check(Core.inAppFolder(d.toFile(), wa) && !Core.inAppFolder(d.toFile(), old), "app folder detection");
        check("WhatsApp".equals(Core.chatApp(wa)) && Core.chatApp(old) == null, "chat app detection");
        check(Core.isUserFile(old) && !Core.isUserFile(new File("level1.dat")), "only familiar types get pre-ticked");

        List<List<File>> g = Core.duplicates(files, null);
        check(g.size() == 1 && g.get(0).size() == 3, "only identical non-empty files are grouped");
        check(g.get(0).get(0).equals(old), "oldest copy is kept");
        check(Core.wasted(g.get(0)) == 20, "wasted bytes");
        check(Core.duplicates(files, (done, total) -> false).isEmpty(), "cancelled scan returns nothing");

        String head = "x".repeat(70_000);
        File big1 = put(d, "c/big1.bin", head + "A", 1), big2 = put(d, "c/big2.bin", head + "B", 1);
        check(Core.duplicates(List.of(big1, big2), null).isEmpty(), "same start, different end is not a duplicate");
        check(Core.sha256(put(d, "c/abc", "abc", 1))
                .equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"), "sha256");

        check(Core.INSTALLER.equals(Core.junkReason(new File("x.APK"))), "apk is junk");
        check(Core.TEMP.equals(Core.junkReason(new File("x.log"))), "log is junk");
        check(Core.PARTIAL.equals(Core.junkReason(new File("x.crdownload"))), "partial download is junk");
        check(Core.junkReason(new File("x.jpg")) == null, "photo is not junk");

        Core.Photo large = photo(d, "p/large.jpg", 7, 128, 96), small = photo(d, "p/small.jpg", 7, 64, 48);
        Core.Photo different = photo(d, "p/different.jpg", 8, 128, 96), tall = photo(d, "p/tall.jpg", 7, 96, 128);
        int near = Core.distance(large.print, small.print), far = Core.distance(large.print, different.print);
        System.out.println("    resized copy distance " + near + ", different picture " + far);
        check(near <= 20 && far > 60, "fingerprint separates copies from other pictures");
        List<List<Core.Photo>> s = Core.similar(List.of(small, different, tall, large));
        check(s.size() == 1 && s.get(0).size() == 2, "only the look-alike pair is grouped");
        check(s.get(0).get(0) == large, "highest resolution is kept");
        int[] flat = new int[64 * 64];
        Arrays.fill(flat, 0xFF202020);
        check(Core.fingerprint(flat, 64, 64) == null, "plain pictures are never compared");

        Core.Traits t = new Core.Traits();
        t.fromStore = true;
        check(Core.level(t) == 0, "plain store app is fine");
        t.overlay = true;
        check(Core.level(t) == 0, "overlay alone is fine for a store app");
        t.fromStore = false;
        t.accessibility = true;
        check(Core.level(t) == 2, "sideloaded accessibility app is flagged high");
        check(Core.reasons(t).size() == 3, "reasons listed");

        check(Core.size(1536).equals("1.5 KB"), "size format");
        check(Core.count(1, "file").equals("1 file") && Core.count(2, "set").equals("2 sets"), "plurals");
        check(Core.monthsOld("2026-09-05", 2026, 12) == 3 && Core.monthsOld("", 2026, 12) == -1, "patch age");
        check(Core.timeout(Integer.MAX_VALUE).equals("Never") && Core.timeout(30_000).equals("30 seconds")
                && Core.timeout(120_000).equals("2 minutes"), "timeout text");
        System.out.println("ALL PASSED");
    }
}
