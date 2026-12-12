package com.arceas.sweep;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The paced loop that checks a list of files with VirusTotal. Plain Java, tested on any JVM. */
public final class VtScan {
    private VtScan() {}

    /** A free key allows 4 questions a minute; this stays just under. */
    public static final long GAP = 15_500, QUOTA_WAIT = 65_000, RETRY_WAIT = 5_000;
    /** How long an answer is reused. Files VirusTotal has not seen are asked again sooner. */
    public static final long FRESH = 7L * 24 * 3600 * 1000, FRESH_UNKNOWN = 24L * 3600 * 1000;

    /** Lower is checked first. */
    public static final int CHAT_APK = 0, OTHER_APK = 1, SIDELOADED = 2, FLAGGED = 3, OTHER_APP = 4;

    public interface Lookup { VirusTotal.Verdict ask(String sha256) throws VirusTotal.Problem; }

    public interface Cache {
        VirusTotal.Verdict get(String sha256);
        void put(String sha256, VirusTotal.Verdict verdict);
    }

    public interface Clock {
        long now();
        void sleep(long ms) throws InterruptedException;
    }

    public interface Listener {
        /** Called before each file and every second of a wait. Return false to stop. */
        boolean working(int done, int total, String name, long waitMs);

        void answered(Item item);
    }

    public static final class Item {
        public final String name, where;
        public final File file;
        public final int priority;
        public final Object tag;            // the owner's own data, such as a package name
        public String sha256;
        public VirusTotal.Verdict verdict;  // null until answered
        public boolean unreadable;

        public Item(String name, String where, File file, int priority, Object tag) {
            this.name = name;
            this.where = where;
            this.file = file;
            this.priority = priority;
            this.tag = tag;
        }
    }

    /** The items worth checking, most worrying first. Without everything, ordinary store apps are left out. */
    public static List<Item> pick(List<Item> all, boolean everything) {
        List<Item> out = new ArrayList<>();
        for (Item i : all) if (everything || i.priority < OTHER_APP) out.add(i);
        out.sort(Comparator.comparingInt((Item i) -> i.priority));   // stable: ties keep their order
        return out;
    }

    /**
     * Checks every item, reusing saved answers. Returns what stopped it, or null when it finished
     * or the listener asked it to stop. Answers are saved as they arrive, so a stopped scan loses nothing.
     */
    public static VirusTotal.Problem run(List<Item> items, Lookup lookup, Cache cache, Clock clock,
                                         Listener out, boolean ignoreSaved, long gap) {
        long last = clock.now() - gap;
        int done = 0, total = items.size();
        try {
            for (Item it : items) {
                if (!out.working(done, total, it.name, 0)) return null;
                try {
                    it.sha256 = Core.sha256(it.file);
                } catch (IOException e) {
                    it.unreadable = true;
                    out.answered(it);
                    done++;
                    continue;
                }
                VirusTotal.Verdict v = ignoreSaved ? null : cache.get(it.sha256);
                if (v != null && clock.now() - v.asked > (v.known ? FRESH : FRESH_UNKNOWN)) v = null;
                int quota = 0, offline = 0;
                while (v == null) {
                    if (!pause(gap - (clock.now() - last), clock, out, done, total, it.name)) return null;
                    last = clock.now();
                    try {
                        v = lookup.ask(it.sha256);
                        cache.put(it.sha256, v);
                    } catch (VirusTotal.Problem p) {
                        long wait;
                        if (p.kind == VirusTotal.Problem.QUOTA && ++quota < 3) wait = QUOTA_WAIT;
                        else if (p.kind == VirusTotal.Problem.OFFLINE && ++offline < 3) wait = RETRY_WAIT;
                        else return p;
                        if (!pause(wait, clock, out, done, total, it.name)) return null;
                    }
                }
                it.verdict = v;
                out.answered(it);
                done++;
            }
            out.working(done, total, "", 0);
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private static boolean pause(long ms, Clock clock, Listener out, int done, int total, String name)
            throws InterruptedException {
        for (long left = ms; left > 0; ) {
            if (!out.working(done, total, name, left)) return false;
            long slice = Math.min(left, 1000);
            clock.sleep(slice);
            left -= slice;
        }
        return true;
    }
}
