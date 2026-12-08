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
        Files.createSymbolicLink(d.resolve("link.jpg"), old.toPath());

        List<File> files = Core.walk(d.toFile());
        check(files.size() == 5, "walk skips hidden entries, Android/ and symlinks");
        List<List<File>> g = Core.duplicates(files);
        check(g.size() == 1 && g.get(0).size() == 2, "only identical non-empty files are grouped");
        check(g.get(0).get(0).equals(old), "oldest copy is kept");
        check(Core.wasted(g.get(0)) == 10, "wasted bytes");

        check("Installer file".equals(Core.junkReason(new File("x.APK"))), "apk is junk");
        check(Core.junkReason(new File("x.jpg")) == null, "photo is not junk");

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
        System.out.println("ALL PASSED");
    }
}
