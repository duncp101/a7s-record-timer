package com.github.recordtimer;

import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Power diagnostics (0.5): what stops the processor deep-sleeping, and
 * whether processor speed control exists. Only reads files; changes nothing.
 * Nothing here runs while Wildeye is asleep: one snapshot as it goes to
 * sleep, one when it wakes, and the difference goes into the log.
 */
public final class PowerDiag {
    private PowerDiag() { }

    private static final String WAKELOCKS = "/proc/wakelocks";

    /** name -> { count, total_time ns, active_since ns } */
    private static Map<String, long[]> before;
    private static long beforeUptime;

    // ------------------------------------------------------------------

    /** Once per app start: what the kernel offers for power control. */
    public static void logSystemInfo() {
        Logger.log("POWER INFO ----");
        logFile("/sys/power/state", "sleep states offered");
        logFile("/sys/power/wake_lock", "app wake locks held now");
        logFile("/sys/power/wait_for_fb_sleep", null);
        File wl = new File(WAKELOCKS);
        Logger.log("  " + WAKELOCKS + ": " + (wl.exists() ? (wl.canRead() ? "readable" : "exists, NOT readable") : "missing"));
        String cpuDir = "/sys/devices/system/cpu";
        String[] cpus = new File(cpuDir).list();
        Logger.log("  cpus: " + (cpus == null ? "(can't list)" : join(cpus)));
        logFile(cpuDir + "/online", "cpus online");
        String f = cpuDir + "/cpu0/cpufreq";
        File fd = new File(f);
        if (!fd.exists()) {
            Logger.log("  PROCESSOR SPEED CONTROL: none (" + f + " missing)");
        } else {
            String[] names = fd.list();
            Logger.log("  PROCESSOR SPEED CONTROL: present: " + (names == null ? "?" : join(names)));
            String[] want = { "scaling_governor", "scaling_available_governors", "scaling_cur_freq",
                    "cpuinfo_cur_freq", "scaling_min_freq", "scaling_max_freq",
                    "cpuinfo_min_freq", "cpuinfo_max_freq", "scaling_available_frequencies" };
            for (String w : want) {
                File x = new File(f, w);
                if (x.exists()) logFile(x.getPath(), (x.canWrite() ? "[writable] " : "") + w);
            }
        }
        logFile("/proc/cpuinfo", "cpuinfo", 6);
        // What is holding the processor awake right now (while awake).
        Map<String, long[]> now = readWakelocks();
        if (now != null) logActive("  held now (awake):", now);
        Logger.log("POWER INFO end");
    }

    /** Call as Wildeye goes to sleep. */
    public static void beforeSleep() {
        before = readWakelocks();
        beforeUptime = SystemClock.uptimeMillis();
    }

    /** Call as Wildeye wakes: logs which wake locks were held during the sleep. */
    public static void afterSleep() {
        Map<String, long[]> after = readWakelocks();
        if (before == null || after == null) {
            Logger.log("WAKE LOCKS during sleep: not available (" + WAKELOCKS + " unreadable)");
            return;
        }
        long nowNs = SystemClock.uptimeMillis() * 1000000L;
        final Map<String, Long> held = new HashMap<String, Long>();
        final Map<String, Long> times = new HashMap<String, Long>();
        for (Map.Entry<String, long[]> e : after.entrySet()) {
            long[] a = e.getValue();
            long[] b = before.get(e.getKey());
            long ms = (a[1] - (b == null ? 0 : b[1])) / 1000000L;
            // Still held: add the time since it was taken (but not before sleep began).
            if (a[2] > 0) {
                long since = Math.max(a[2], beforeUptime * 1000000L);
                ms += Math.max(0, (nowNs - since) / 1000000L);
            }
            // Held before sleep and released during it: total_time already covers it.
            long n = a[0] - (b == null ? 0 : b[0]);
            if (ms > 0 || n > 0) {
                held.put(e.getKey(), ms);
                times.put(e.getKey(), n);
            }
        }
        long sleepMs = SystemClock.uptimeMillis() - beforeUptime;
        if (held.isEmpty()) {
            Logger.log("WAKE LOCKS during sleep: none held (sleep " + sleepMs / 1000 + "s)");
            return;
        }
        List<String> keys = new ArrayList<String>(held.keySet());
        Collections.sort(keys, new Comparator<String>() {
            public int compare(String x, String y) { return held.get(y).compareTo(held.get(x)); }
        });
        Logger.log("WAKE LOCKS during sleep (awake time " + sleepMs / 1000 + "s; longest first):");
        int shown = 0;
        for (String k : keys) {
            if (shown++ >= 12) break;
            long ms = held.get(k);
            long pct = sleepMs > 0 ? ms * 100 / sleepMs : 0;
            Logger.log("  " + k + ": held " + ms / 1000 + "s (" + pct + "%), taken " + times.get(k) + "x"
                    + (after.get(k)[2] > 0 ? ", STILL HELD" : ""));
        }
        logActive("  held now (just woken):", after);
    }

    // ------------------------------------------------------------------

    private static void logActive(String title, Map<String, long[]> m) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, long[]> e : m.entrySet()) {
            if (e.getValue()[2] > 0) sb.append(sb.length() > 0 ? ", " : "").append(e.getKey());
        }
        Logger.log(title + " " + (sb.length() == 0 ? "none" : sb));
    }

    /** Parses /proc/wakelocks using its header row. null if unreadable. */
    static Map<String, long[]> readWakelocks() {
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(WAKELOCKS), 8192);
            String header = r.readLine();
            if (header == null) return null;
            String[] cols = header.split("\t");
            int cCount = idx(cols, "count"), cTotal = idx(cols, "total_time"), cActive = idx(cols, "active_since");
            Map<String, long[]> out = new HashMap<String, long[]>();
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t");
                if (p.length < 2) continue;
                String name = p[0].replace("\"", "");
                out.put(name, new long[] { num(p, cCount), num(p, cTotal), num(p, cActive) });
            }
            return out;
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
        }
    }

    private static int idx(String[] cols, String name) {
        for (int i = 0; i < cols.length; i++) if (cols[i].trim().equals(name)) return i;
        return -1;
    }

    private static long num(String[] p, int i) {
        if (i < 0 || i >= p.length) return 0;
        try { return Long.parseLong(p[i].trim()); } catch (Throwable t) { return 0; }
    }

    private static void logFile(String path, String label) { logFile(path, label, 3); }

    private static void logFile(String path, String label, int maxLines) {
        File f = new File(path);
        if (!f.exists()) { if (label != null) Logger.log("  " + label + ": (" + path + " missing)"); return; }
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(f), 1024);
            StringBuilder sb = new StringBuilder();
            String line;
            int n = 0;
            while ((line = r.readLine()) != null && n++ < maxLines) sb.append(n > 1 ? " | " : "").append(line.trim());
            Logger.log("  " + (label == null ? path : label) + ": " + (sb.length() == 0 ? "(empty)" : sb));
        } catch (Throwable t) {
            Logger.log("  " + (label == null ? path : label) + ": can't read (" + t.getClass().getSimpleName() + ")");
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
        }
    }

    private static String join(String[] a) {
        StringBuilder sb = new StringBuilder();
        for (String s : a) sb.append(sb.length() > 0 ? " " : "").append(s);
        return sb.toString();
    }
}
