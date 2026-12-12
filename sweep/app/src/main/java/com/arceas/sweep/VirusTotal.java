package com.arceas.sweep;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Asks VirusTotal what it knows about a file, by fingerprint. Plain Java, tested on any JVM. */
public final class VirusTotal {
    private VirusTotal() {}

    public static final String BASE = "https://www.virustotal.com/api/v3/";

    /** What VirusTotal said about one file. */
    public static final class Verdict {
        public final boolean known;
        public final int malicious, suspicious, engines;
        public final String label;   // threat name such as "trojan.agent/xyz", may be empty
        public final long asked;     // when we asked, in milliseconds

        public Verdict(boolean known, int malicious, int suspicious, int engines, String label, long asked) {
            this.known = known;
            this.malicious = malicious;
            this.suspicious = suspicious;
            this.engines = engines;
            this.label = label == null ? "" : label.replaceAll("[\\r\\n]+", " ");
            this.asked = asked;
        }

        /** Engines that flagged the file. */
        public int flags() { return malicious + suspicious; }

        /** -1 VirusTotal has no answer, 0 nothing found, 1 low (1-2 engines), 2 suspicious (3-9), 3 dangerous (10+). */
        public int risk() {
            if (!known) return -1;
            int f = flags();
            return f == 0 ? 0 : f < 3 ? 1 : f < 10 ? 2 : 3;
        }

        public String encode() {
            return (known ? 1 : 0) + "," + malicious + "," + suspicious + "," + engines + "," + asked + "," + label;
        }

        /** Reads what encode wrote, or null if it is damaged. */
        public static Verdict decode(String s) {
            if (s == null) return null;
            String[] p = s.split(",", 6);
            if (p.length < 5) return null;
            try {
                return new Verdict(p[0].equals("1"), Integer.parseInt(p[1]), Integer.parseInt(p[2]),
                        Integer.parseInt(p[3]), p.length > 5 ? p[5] : "", Long.parseLong(p[4]));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /** Something the person can act on. */
    public static final class Problem extends Exception {
        private static final long serialVersionUID = 1L;
        public static final int BAD_KEY = 1, QUOTA = 2, OFFLINE = 3, SERVER = 4;
        public final int kind;

        public Problem(int kind, String message) {
            super(message);
            this.kind = kind;
        }
    }

    private static final Pattern STATS = Pattern.compile("\"last_analysis_stats\"\\s*:\\s*\\{([^}]*)\\}");
    private static final Pattern LABEL = Pattern.compile("\"suggested_threat_label\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    /** Looks one file up. A fingerprint VirusTotal has never seen gives a Verdict that is not known. */
    public static Verdict lookup(String base, String key, String sha256, long now) throws Problem {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) URI.create(base + "files/" + sha256).toURL().openConnection();
            c.setConnectTimeout(15_000);
            c.setReadTimeout(25_000);
            c.setRequestProperty("x-apikey", key);
            c.setRequestProperty("accept", "application/json");
            c.setRequestProperty("user-agent", "Sweep");
            int code = c.getResponseCode();
            if (code == 200) return parse(read(c.getInputStream()), now);
            if (code == 404) return new Verdict(false, 0, 0, 0, "", now);
            if (code == 401 || code == 403) throw new Problem(Problem.BAD_KEY, "VirusTotal did not accept the key");
            if (code == 429) throw new Problem(Problem.QUOTA, "VirusTotal limit reached");
            throw new Problem(Problem.SERVER, "VirusTotal returned error " + code);
        } catch (IOException e) {
            throw new Problem(Problem.OFFLINE, "Could not reach VirusTotal");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static Verdict parse(String body, long now) {
        Matcher m = STATS.matcher(body);
        if (!m.find()) return new Verdict(false, 0, 0, 0, "", now);
        String stats = m.group(1);
        int malicious = number(stats, "malicious"), suspicious = number(stats, "suspicious");
        int engines = malicious + suspicious + number(stats, "harmless") + number(stats, "undetected");
        if (engines == 0) return new Verdict(false, 0, 0, 0, "", now);   // known, but not analysed yet
        Matcher l = LABEL.matcher(body);
        String label = l.find() ? l.group(1).replace("\\/", "/").replace("\\\"", "\"").replace("\\\\", "\\") : "";
        return new Verdict(true, malicious, suspicious, engines, label, now);
    }

    private static int number(String stats, String name) {
        Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*(\\d{1,9})").matcher(stats);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static String read(InputStream in) throws IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int total = 0;
            for (int n; total < 4_000_000 && (n = s.read(buf)) > 0; total += n) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
