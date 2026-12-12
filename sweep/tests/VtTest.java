import com.arceas.sweep.Core;
import com.arceas.sweep.VirusTotal;
import com.arceas.sweep.VirusTotal.Problem;
import com.arceas.sweep.VirusTotal.Verdict;
import com.arceas.sweep.VtScan;
import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Tests the VirusTotal client against a local fake server, and the scan loop with a fake clock. */
public class VtTest {
    static final String KEY = "goodkey1234";
    static final long DAY = 24L * 3600 * 1000;

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("ok  " + what);
    }

    /** Shaped like VirusTotal's answer: engine results first, with words that look like the stats keys. */
    static String body(int malicious, int suspicious, int harmless, int undetected, String label) {
        return "{\"data\":{\"id\":\"x\",\"type\":\"file\",\"attributes\":{"
                + "\"last_analysis_results\":{\"EngineA\":{\"category\":\"malicious\",\"engine_name\":\"EngineA\","
                + "\"result\":\"Trojan.Test\",\"method\":\"blacklist\"},\"EngineB\":{\"category\":\"undetected\","
                + "\"engine_name\":\"EngineB\",\"result\":null,\"method\":\"blacklist\"}},"
                + "\"last_analysis_stats\":{\"harmless\":" + harmless + ",\"type-unsupported\":3,\"suspicious\":"
                + suspicious + ",\"confirmed-timeout\":0,\"timeout\":1,\"failure\":0,\"malicious\":" + malicious
                + ",\"undetected\":" + undetected + "},\"meaningful_name\":\"test.apk\""
                + (label == null ? "" : ",\"popular_threat_classification\":{\"suggested_threat_label\":\"" + label
                + "\",\"popular_threat_category\":[{\"count\":9,\"value\":\"trojan\"}]}")
                + "}}}";
    }

    static String hash(char c) { return String.valueOf(c).repeat(64); }

    static class Clock implements VtScan.Clock {
        long t = 1_000_000_000_000L;
        public long now() { return t; }
        public void sleep(long ms) { t += ms; }
    }

    static class MapCache implements VtScan.Cache {
        final Map<String, Verdict> m = new HashMap<>();
        public Verdict get(String h) { return m.get(h); }
        public void put(String h, Verdict v) { m.put(h, v); }
    }

    static class Out implements VtScan.Listener {
        int calls, stopAfter = Integer.MAX_VALUE, lastDone = -1, lastTotal = -1;
        final List<String> answered = new ArrayList<>();
        public boolean working(int done, int total, String name, long wait) {
            lastDone = done;
            lastTotal = total;
            return ++calls <= stopAfter;
        }
        public void answered(VtScan.Item it) { answered.add(it.name); }
    }

    /** Answers every question with "nothing found", except where the script says otherwise (null = answer). */
    static class Fake implements VtScan.Lookup {
        final Clock clock;
        final List<Problem> script = new ArrayList<>();
        final List<Long> times = new ArrayList<>();
        final List<String> hashes = new ArrayList<>();
        Fake(Clock clock) { this.clock = clock; }
        public Verdict ask(String h) throws Problem {
            Problem failure = times.size() < script.size() ? script.get(times.size()) : null;
            times.add(clock.t);
            hashes.add(h);
            if (failure != null) throw failure;
            return new Verdict(true, 0, 0, 70, "", clock.t);
        }
    }

    static VtScan.Item item(Path dir, String name, String content, int priority) throws Exception {
        Path p = dir.resolve(name);
        Files.writeString(p, content);
        return new VtScan.Item(name, name, p.toFile(), priority, name);
    }

    static Problem problem(int kind) { return new Problem(kind, "test"); }

    static void expectProblem(int kind, String what, VtScan.Lookup call) {
        try {
            call.ask(null);
            throw new AssertionError(what + ": no problem was raised");
        } catch (Problem p) {
            check(p.kind == kind, what);
        }
    }

    public static void main(String[] args) throws Exception {
        // ---- verdicts
        check(new Verdict(false, 0, 0, 0, "", 0).risk() == -1, "unknown file has no risk level");
        int[][] levels = {{0, 0, 0}, {1, 0, 1}, {1, 1, 1}, {2, 1, 2}, {5, 4, 2}, {6, 4, 3}, {40, 2, 3}};
        for (int[] l : levels)
            check(new Verdict(true, l[0], l[1], 70, "", 0).risk() == l[2], l[0] + "+" + l[1] + " detections is level " + l[2]);
        Verdict v = new Verdict(true, 3, 1, 70, "trojan.a,b\nc", 123456789012L);
        Verdict back = Verdict.decode(v.encode());
        check(back != null && back.known && back.malicious == 3 && back.suspicious == 1 && back.engines == 70
                && back.asked == 123456789012L && back.label.equals("trojan.a,b c"), "verdict survives being saved and read back");
        check(Verdict.decode(null) == null && Verdict.decode("junk") == null && Verdict.decode("1,2,3") == null
                && Verdict.decode("1,x,3,4,5,") == null, "damaged saved answers are ignored");

        // ---- the client, against a local fake VirusTotal
        Map<String, Object[]> routes = new HashMap<>();
        routes.put(hash('a'), new Object[]{200, body(0, 0, 0, 70, null)});
        routes.put(hash('b'), new Object[]{200, body(31, 2, 0, 37, "trojan.smsspy\\/test")});
        routes.put(hash('c'), new Object[]{404, "{\"error\":{\"code\":\"NotFoundError\"}}"});
        routes.put(hash('d'), new Object[]{429, "{\"error\":{\"code\":\"QuotaExceededError\"}}"});
        routes.put(hash('e'), new Object[]{500, ""});
        routes.put(hash('f'), new Object[]{200, body(0, 0, 0, 0, null)});
        routes.put(hash('1'), new Object[]{200, "{\"data\":{}}"});
        int[] requests = {0};
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api/v3/files/", ex -> {
            requests[0]++;
            String path = ex.getRequestURI().getPath();
            Object[] r = routes.get(path.substring(path.lastIndexOf('/') + 1));
            int code = 404;
            String text = "{}";
            if (!KEY.equals(ex.getRequestHeaders().getFirst("x-apikey"))) {
                code = 401;
                text = "{\"error\":{\"code\":\"WrongCredentialsError\"}}";
            } else if (r != null) {
                code = (Integer) r[0];
                text = (String) r[1];
            }
            byte[] out = text.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("content-type", "application/json");
            ex.sendResponseHeaders(code, out.length == 0 ? -1 : out.length);
            if (out.length > 0) try (OutputStream o = ex.getResponseBody()) { o.write(out); }
            ex.close();
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/api/v3/";
        try {
            Verdict clean = VirusTotal.lookup(base, KEY, hash('a'), 5L);
            check(clean.known && clean.risk() == 0 && clean.engines == 70 && clean.asked == 5L,
                    "clean file: 70 engines, none flag it");
            Verdict bad = VirusTotal.lookup(base, KEY, hash('b'), 5L);
            check(bad.risk() == 3 && bad.malicious == 31 && bad.suspicious == 2 && bad.engines == 70
                    && bad.label.equals("trojan.smsspy/test"), "dangerous file: counts and threat name read");
            Verdict unknown = VirusTotal.lookup(base, KEY, hash('c'), 5L);
            check(!unknown.known && unknown.risk() == -1, "404 means VirusTotal has never seen the file");
            check(!VirusTotal.lookup(base, KEY, hash('f'), 5L).known, "known but not analysed yet counts as unknown");
            check(!VirusTotal.lookup(base, KEY, hash('1'), 5L).known, "an answer without stats counts as unknown");
            expectProblem(Problem.BAD_KEY, "wrong key is reported", h -> VirusTotal.lookup(base, "wrong", hash('a'), 0));
            expectProblem(Problem.QUOTA, "limit reached is reported", h -> VirusTotal.lookup(base, KEY, hash('d'), 0));
            expectProblem(Problem.SERVER, "server error is reported", h -> VirusTotal.lookup(base, KEY, hash('e'), 0));
            expectProblem(Problem.OFFLINE, "no connection is reported",
                    h -> VirusTotal.lookup("http://127.0.0.1:1/api/v3/", KEY, hash('a'), 0));

            // ---- the whole thing together: real files, real HTTP, fake clock
            Path dir = Files.createTempDirectory("vt");
            VtScan.Item bad1 = item(dir, "bad.apk", "bad-content", VtScan.CHAT_APK);
            VtScan.Item clean1 = item(dir, "clean.apk", "clean-content", VtScan.OTHER_APK);
            VtScan.Item unknown1 = item(dir, "unknown.apk", "unknown-content", VtScan.SIDELOADED);
            routes.put(Core.sha256(bad1.file), new Object[]{200, body(12, 0, 0, 58, "adware.test")});
            routes.put(Core.sha256(clean1.file), new Object[]{200, body(0, 0, 0, 70, null)});
            Clock clock = new Clock();
            MapCache cache = new MapCache();
            Out out = new Out();
            requests[0] = 0;
            Problem stopped = VtScan.run(List.of(bad1, clean1, unknown1),
                    h -> VirusTotal.lookup(base, KEY, h, clock.now()), cache, clock, out, false, 0);
            check(stopped == null && bad1.verdict.risk() == 3 && clean1.verdict.risk() == 0
                    && unknown1.verdict.risk() == -1, "files, HTTP and scan loop work together");
            check(requests[0] == 3 && cache.m.size() == 3 && out.lastDone == 3 && out.lastTotal == 3,
                    "three questions asked, three answers saved, progress reaches the end");
            check(clock.t == 1_000_000_000_000L, "a gap of zero never waits");
            Problem wrong = VtScan.run(List.of(bad1), h -> VirusTotal.lookup(base, "wrong", h, clock.now()),
                    new MapCache(), clock, new Out(), false, 0);
            check(wrong != null && wrong.kind == Problem.BAD_KEY, "a wrong key stops the scan with BAD_KEY");
        } finally {
            server.stop(0);
        }

        // ---- the scan loop alone
        Path dir = Files.createTempDirectory("scan");
        List<VtScan.Item> three = List.of(item(dir, "a", "content-a", 1), item(dir, "b", "content-b", 1),
                item(dir, "c", "content-c", 1));
        Clock clock = new Clock();
        long start = clock.t;
        Fake fake = new Fake(clock);
        MapCache cache = new MapCache();
        check(VtScan.run(three, fake, cache, clock, new Out(), false, VtScan.GAP) == null, "plain scan finishes");
        check(fake.times.size() == 3 && fake.times.get(0) == start, "the first question is asked at once");
        check(fake.times.get(1) - fake.times.get(0) >= VtScan.GAP && fake.times.get(2) - fake.times.get(1) >= VtScan.GAP,
                "questions are spaced to stay under 4 a minute");
        check(fake.times.get(1) - fake.times.get(0) < VtScan.GAP + 1000, "and no longer than needed");

        VtScan.run(three, fake, cache, clock, new Out(), false, VtScan.GAP);
        check(fake.times.size() == 3 && three.get(2).verdict != null, "saved answers are reused, nothing asked again");
        VtScan.run(three, fake, cache, clock, new Out(), true, VtScan.GAP);
        check(fake.times.size() == 6, "ignoring saved answers asks again");

        MapCache old = new MapCache();
        String ha = Core.sha256(three.get(0).file), hb = Core.sha256(three.get(1).file), hc = Core.sha256(three.get(2).file);
        old.put(ha, new Verdict(true, 0, 0, 70, "", clock.t - 8 * DAY));
        old.put(hb, new Verdict(true, 0, 0, 70, "", clock.t - 3 * DAY));
        old.put(hc, new Verdict(false, 0, 0, 0, "", clock.t - 2 * DAY));
        Fake f2 = new Fake(clock);
        VtScan.run(three, f2, old, clock, new Out(), false, 0);
        check(f2.hashes.equals(List.of(ha, hc)), "answers older than a week, and unknowns older than a day, are asked again");
        old.put(hc, new Verdict(false, 0, 0, 0, "", clock.t - 2 * 3600 * 1000L));
        Fake f3 = new Fake(clock);
        VtScan.run(List.of(three.get(2)), f3, old, clock, new Out(), false, 0);
        check(f3.hashes.isEmpty(), "a recent unknown is not asked again");

        Fake q = new Fake(clock);
        q.script.add(problem(Problem.QUOTA));
        long t0 = clock.t;
        check(VtScan.run(List.of(three.get(0)), q, new MapCache(), clock, new Out(), false, VtScan.GAP) == null
                && three.get(0).verdict != null, "limit reached once: waits and succeeds");
        check(q.times.size() == 2 && q.times.get(1) - q.times.get(0) >= VtScan.QUOTA_WAIT, "it waited over a minute first");

        Fake qq = new Fake(clock);
        qq.script.addAll(Arrays.asList(null, problem(Problem.QUOTA), problem(Problem.QUOTA), problem(Problem.QUOTA)));
        MapCache saved = new MapCache();
        List<VtScan.Item> fresh = List.of(item(dir, "n1", "n-1", 1), item(dir, "n2", "n-2", 1), item(dir, "n3", "n-3", 1));
        Problem gaveUp = VtScan.run(fresh, qq, saved, clock, new Out(), false, VtScan.GAP);
        check(gaveUp != null && gaveUp.kind == Problem.QUOTA && qq.times.size() == 4, "limit reached three times: gives up");
        check(fresh.get(0).verdict != null && fresh.get(1).verdict == null && fresh.get(2).verdict == null
                && saved.m.size() == 1, "what was checked before is kept");

        Fake bk = new Fake(clock);
        bk.script.add(problem(Problem.BAD_KEY));
        Problem rejected = VtScan.run(three, bk, new MapCache(), clock, new Out(), false, 0);
        check(rejected != null && rejected.kind == Problem.BAD_KEY && bk.times.size() == 1, "wrong key stops at once");

        Fake of = new Fake(clock);
        of.script.addAll(Arrays.asList(problem(Problem.OFFLINE), problem(Problem.OFFLINE), null));
        check(VtScan.run(List.of(three.get(0)), of, new MapCache(), clock, new Out(), false, VtScan.GAP) == null
                && of.times.size() == 3, "a flaky connection is retried");
        check(of.times.get(1) - of.times.get(0) >= VtScan.GAP, "and retries still respect the pacing");
        Fake dead = new Fake(clock);
        dead.script.addAll(Arrays.asList(problem(Problem.OFFLINE), problem(Problem.OFFLINE), problem(Problem.OFFLINE)));
        Problem offline = VtScan.run(three, dead, new MapCache(), clock, new Out(), false, 0);
        check(offline != null && offline.kind == Problem.OFFLINE && dead.times.size() == 3, "no connection: gives up after three tries");

        Fake stopFake = new Fake(clock);
        Out stopper = new Out();
        stopper.stopAfter = 2;
        List<VtScan.Item> pending = List.of(item(dir, "s1", "s-1", 1), item(dir, "s2", "s-2", 1));
        check(VtScan.run(pending, stopFake, new MapCache(), clock, stopper, false, VtScan.GAP) == null
                && stopFake.hashes.size() == 1 && stopper.answered.equals(List.of("s1")), "leaving the screen stops the scan");

        VtScan.Item ghost = new VtScan.Item("ghost", "ghost", new File(dir.toFile(), "missing"), 1, "ghost");
        Out ghosts = new Out();
        Fake f4 = new Fake(clock);
        VtScan.run(List.of(ghost, three.get(0)), f4, new MapCache(), clock, ghosts, false, 0);
        check(ghost.unreadable && ghost.verdict == null && f4.hashes.size() == 1 && ghosts.answered.size() == 2,
                "an unreadable file is skipped and the scan goes on");

        Fake f5 = new Fake(clock);
        List<VtScan.Item> twins = List.of(item(dir, "t1", "same-bytes", 1), item(dir, "t2", "same-bytes", 1));
        VtScan.run(twins, f5, new MapCache(), clock, new Out(), false, 0);
        check(f5.hashes.size() == 1 && twins.get(1).verdict != null, "identical files are asked about once");

        List<VtScan.Item> mixed = new ArrayList<>();
        int[] priorities = {VtScan.OTHER_APP, VtScan.SIDELOADED, VtScan.CHAT_APK, VtScan.FLAGGED, VtScan.OTHER_APK, VtScan.SIDELOADED};
        for (int i = 0; i < priorities.length; i++) mixed.add(new VtScan.Item("m" + i, "", new File("m" + i), priorities[i], null));
        StringBuilder quick = new StringBuilder(), everything = new StringBuilder();
        for (VtScan.Item i : VtScan.pick(mixed, false)) quick.append(i.name).append(' ');
        for (VtScan.Item i : VtScan.pick(mixed, true)) everything.append(i.name).append(' ');
        check(quick.toString().equals("m2 m4 m1 m5 m3 "), "quick scan: chat APKs first, then files, then sideloaded, then flagged");
        check(everything.toString().equals("m2 m4 m1 m5 m3 m0 "), "full scan adds ordinary apps last");
        System.out.println("ALL PASSED");
    }
}
