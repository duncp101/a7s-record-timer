package com.github.recordtimer;

import android.content.Context;
import android.os.Environment;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * TRIGLOG.TXT (and TRIGLOG.HTM) on the card root.
 *
 * 2.1: every trigger with its date and time, totals at the top.
 * 2.2: the clip file each trigger recorded, a quick list of clips, and
 *      stand-out triggers marked: ones on their own (nothing else within
 *      30 minutes) and ones in the early morning / evening / night. The
 *      .txt marks them with a star; the .html shows them in bold red.
 *
 * Events are kept in the camera's internal memory while the trap runs (the
 * card can't be written while the recorder exists) and the card files are
 * rebuilt at safe moments: when Wildeye opens and when it closes. The camera
 * names the clip files itself, so clips are matched afterwards by their file
 * times. Deleting TRIGLOG.TXT from the card starts a fresh log.
 */
public class TriggerLog {
    /** Nothing else within this long either side = "on its own". */
    static final long ALONE_MS = 30 * 60 * 1000L;
    /** Triggers from this hour (evening) until DAY_START are marked. */
    static final int EVENING_FROM = 18, DAY_START = 8;

    private static File pending, all, written;

    static class Event {
        String date, time, text, clip = "";
        long when;
        boolean alone, dark;
        boolean recorded() { return text.startsWith("Recorded"); }
        String flags() {
            String f = "";
            if (alone) f = "on its own";
            if (dark) f += (f.length() > 0 ? ", " : "") + timeOfDay();
            return f;
        }
        String timeOfDay() {
            int h = Integer.parseInt(time.substring(0, 2));
            if (h >= 4 && h < DAY_START) return "early morning";
            if (h >= EVENING_FROM && h < 23) return "evening";
            return "night";
        }
        String store() { return date + "|" + time + "|" + when + "|" + clip + "|" + text; }
        static Event parse(String line) {
            String[] p = line.split("\\|", 5);
            if (p.length == 3) {
                // 2.1 format: date|time|text
                Event e = new Event();
                e.date = p[0]; e.time = p[1]; e.text = p[2];
                try {
                    java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
                    f.setTimeZone(CameraClock.zone());
                    e.when = f.parse(p[0] + " " + p[1]).getTime();
                } catch (Throwable x) { return null; }
                return e;
            }
            if (p.length != 5) return null;
            Event e = new Event();
            e.date = p[0]; e.time = p[1]; e.clip = p[3]; e.text = p[4];
            try { e.when = Long.parseLong(p[2]); } catch (NumberFormatException x) { return null; }
            return e;
        }
    }

    public static File cardFile() {
        // 2.3: the camera's card only takes short 8.3 names (Triggerlog.txt failed).
        return new File(Environment.getExternalStorageDirectory(), "TRIGLOG.TXT");
    }

    public static File htmlFile() {
        return new File(Environment.getExternalStorageDirectory(), "TRIGLOG.HTM");
    }

    public static synchronized void init(Context ctx) {
        pending = new File(ctx.getFilesDir(), "triggerlog-pending.txt");
        all = new File(ctx.getFilesDir(), "triggerlog-all.txt");
        written = new File(ctx.getFilesDir(), "triggerlog-written");
    }

    /** Note an event. Safe at any time: writes to internal memory only. */
    public static synchronized void add(String what) {
        Logger.log("triggerlog: " + what);
        if (pending == null) return;
        try {
            Event e = new Event();
            e.when = CameraClock.now();
            e.date = CameraClock.format("yyyy-MM-dd", e.when);
            e.time = CameraClock.format("HH:mm:ss", e.when);
            e.text = what.replace('\n', ' ').replace('|', '/');
            BufferedWriter w = new BufferedWriter(new FileWriter(pending, true));
            w.append(e.store());
            w.newLine();
            w.close();
        } catch (Throwable ignored) { }
    }

    private static List<Event> read(File f) {
        List<Event> out = new ArrayList<Event>();
        if (f == null || !f.exists()) return out;
        try {
            BufferedReader r = new BufferedReader(new FileReader(f));
            String line;
            while ((line = r.readLine()) != null) {
                Event e = Event.parse(line);
                if (e != null) out.add(e);
            }
            r.close();
        } catch (Throwable t) { Logger.error("trigger log read", t); }
        return out;
    }

    /** Rebuild Triggerlog.txt / .html. Only call when no recorder exists. */
    public static synchronized void writeToCard() {
        try {
            List<Event> newOnes = read(pending);
            // Deleting TRIGLOG.TXT from the card starts a fresh log (only once
            // it has been written there at least once).
            boolean reset = !cardFile().exists() && written != null && written.exists();
            List<Event> events = reset ? new ArrayList<Event>() : read(all);
            events.addAll(newOnes);
            boolean needClips = false;
            for (Event e : events) if (e.recorded() && e.clip.length() == 0) needClips = true;
            if (newOnes.isEmpty() && !needClips && cardFile().exists()) return;

            if (needClips) matchClips(events);
            markStandOuts(events);

            BufferedWriter w = new BufferedWriter(new FileWriter(all, false));
            for (Event e : events) { w.append(e.store()); w.newLine(); }
            w.close();
            if (pending != null) pending.delete();

            writeText(events);
            try { if (written != null) written.createNewFile(); } catch (Throwable ignored) { }
            writeHtml(events);
        } catch (Throwable t) {
            Logger.error("trigger log to card", t);
        }
    }

    // ------------------------------------------------------------------
    // Clip names: match recorded triggers to clip files by file time.
    // ------------------------------------------------------------------

    private static void listClips(File dir, int depth, List<File> out) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) { if (depth > 0) listClips(f, depth - 1, out); continue; }
            String n = f.getName().toUpperCase();
            if (n.endsWith(".MP4") || n.endsWith(".MTS") || n.endsWith(".MOV") || n.endsWith(".M2TS")) out.add(f);
        }
    }

    static void matchClips(List<Event> events) {
        File root = Environment.getExternalStorageDirectory();
        List<File> files = new ArrayList<File>();
        listClips(new File(root, "PRIVATE/M4ROOT/CLIP"), 0, files);       // XAVC S
        listClips(new File(root, "PRIVATE/AVCHD/BDMV/STREAM"), 0, files);  // AVCHD
        listClips(new File(root, "MP_ROOT"), 1, files);                    // MP4
        listClips(new File(root, "DCIM"), 1, files);
        if (files.isEmpty()) return;
        final long[] times = new long[files.size()];
        String[] names = new String[files.size()];
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < files.size(); i++) { times[i] = files.get(i).lastModified(); names[i] = files.get(i).getName(); order.add(i); }
        Collections.sort(order, new Comparator<Integer>() {
            public int compare(Integer a, Integer b) { return times[a] < times[b] ? -1 : times[a] > times[b] ? 1 : 0; }
        });

        // The clip file's time is when the clip finished. File times and the
        // camera clock can disagree by a time-zone offset, so try offsets in
        // half-hour steps and keep the one that matches the most clips.
        Set<String> taken = new HashSet<String>();
        for (Event e : events) if (e.clip.length() > 0) taken.add(e.clip);
        String[] best = null; int bestCount = 0;
        for (int step = 0; step <= 56; step++) {
            long off = (step % 2 == 0 ? 1 : -1) * ((step + 1) / 2) * 30 * 60 * 1000L;
            String[] got = assign(events, times, names, order, off, taken);
            int n = 0;
            for (String g : got) if (g != null) n++;
            if (n > bestCount) { best = got; bestCount = n; }
        }
        if (best == null) return;
        for (int i = 0; i < events.size(); i++) if (best[i] != null) events.get(i).clip = best[i];
        Logger.log("triggerlog: matched " + bestCount + " clip(s) to triggers");
    }

    private static String[] assign(List<Event> events, long[] times, String[] names, List<Integer> order,
                                   long off, Set<String> takenBefore) {
        String[] got = new String[events.size()];
        Set<String> taken = new HashSet<String>(takenBefore);
        for (int i = 0; i < events.size(); i++) {
            Event e = events.get(i);
            if (!e.recorded() || e.clip.length() > 0) continue;
            long from = e.when - 10000L;
            long to = e.when + 3 * 3600 * 1000L;
            for (int j = i + 1; j < events.size(); j++) {
                if (events.get(j).recorded()) { to = Math.min(to, events.get(j).when + 10000L); break; }
            }
            for (int k : order) {
                long t = times[k] + off;
                if (t < from) continue;
                if (t > to) break;
                if (taken.contains(names[k])) continue;
                got[i] = names[k];
                taken.add(names[k]);
                break;
            }
        }
        return got;
    }

    // ------------------------------------------------------------------
    // Stand-out triggers
    // ------------------------------------------------------------------

    static void markStandOuts(List<Event> events) {
        for (int i = 0; i < events.size(); i++) {
            Event e = events.get(i);
            boolean near = false;
            for (int j = 0; j < events.size() && !near; j++) {
                if (j != i && Math.abs(events.get(j).when - e.when) <= ALONE_MS) near = true;
            }
            e.alone = !near;
            int h = Integer.parseInt(e.time.substring(0, 2));
            e.dark = h >= EVENING_FROM || h < DAY_START;
        }
    }

    // ------------------------------------------------------------------
    // Writing
    // ------------------------------------------------------------------

    private static String pad(String s, int n) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() < n) b.append(' ');
        return b.toString();
    }

    private static int[] counts(List<Event> events) {
        int[] c = new int[5]; // recorded, extended, ignored, failed, stand-out
        for (Event e : events) {
            if (e.text.startsWith("Recorded")) c[0]++;
            else if (e.text.startsWith("Extended")) c[1]++;
            else if (e.text.startsWith("Ignored")) c[2]++;
            else c[3]++;
            if (e.alone || e.dark) c[4]++;
        }
        return c;
    }

    private static void writeText(List<Event> events) throws Exception {
        int[] c = counts(events);
        BufferedWriter w = new BufferedWriter(new FileWriter(cardFile(), false));
        String nl = "\r\n";
        w.append("WILDEYE TRIGGER LOG").append(nl);
        w.append("Updated ").append(CameraClock.format("yyyy-MM-dd HH:mm", CameraClock.now()))
         .append(" (camera clock). Delete this file to start a new log.").append(nl);
        w.append("Open TRIGLOG.HTM in a web browser for the same list with the stand-outs in red.").append(nl).append(nl);
        w.append("Triggers: ").append(String.valueOf(events.size())).append(nl);
        w.append("  Clips recorded:         ").append(String.valueOf(c[0])).append(nl);
        w.append("  Clips extended:         ").append(String.valueOf(c[1])).append(nl);
        w.append("  Ignored (window/delay): ").append(String.valueOf(c[2])).append(nl);
        if (c[3] > 0) w.append("  Failed to record:       ").append(String.valueOf(c[3])).append(nl);
        w.append("  * Stand-outs:           ").append(String.valueOf(c[4]))
         .append("  (on their own, or between ").append(EVENING_FROM + ":00 and 0" + DAY_START + ":00)").append(nl);
        if (!events.isEmpty()) {
            Event f = events.get(0), l = events.get(events.size() - 1);
            w.append("First: ").append(f.date).append(' ').append(f.time)
             .append("   Last: ").append(l.date).append(' ').append(l.time).append(nl);
        }
        w.append(nl).append("CLIPS").append(nl);
        w.append("   Clip          Date        Time").append(nl);
        boolean any = false;
        for (Event e : events) {
            if (!e.recorded()) continue;
            any = true;
            w.append(e.alone || e.dark ? " * " : "   ")
             .append(pad(e.clip.length() > 0 ? e.clip : "(not found)", 14))
             .append(e.date).append("  ").append(e.time);
            if (e.alone || e.dark) w.append("  ").append(e.flags());
            w.append(nl);
        }
        if (!any) w.append("   (no clips yet)").append(nl);

        w.append(nl).append("ALL TRIGGERS").append(nl);
        w.append("     #  Date        Time      Clip          Event").append(nl);
        for (int i = 0; i < events.size(); i++) {
            Event e = events.get(i);
            String n = String.valueOf(i + 1);
            while (n.length() < 4) n = " " + n;
            w.append(e.alone || e.dark ? " *" : "  ").append(n).append("  ")
             .append(e.date).append("  ").append(e.time).append("  ")
             .append(pad(e.clip, 14)).append(e.text);
            if (e.alone || e.dark) w.append("  [").append(e.flags()).append("]");
            w.append(nl);
        }
        if (events.isEmpty()) w.append("   (no triggers yet)").append(nl);
        w.close();
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static void writeHtml(List<Event> events) throws Exception {
        int[] c = counts(events);
        BufferedWriter w = new BufferedWriter(new FileWriter(htmlFile(), false));
        w.append("<!DOCTYPE html><html><head><meta charset='utf-8'><title>Wildeye trigger log</title><style>")
         .append("body{font-family:-apple-system,Segoe UI,Helvetica,Arial,sans-serif;color:#1e2420;margin:28px;max-width:960px}")
         .append("h1{color:#23402f;margin:0 0 4px}h2{color:#23402f;margin-top:28px}.sub{color:#5e655f}")
         .append(".tot{display:flex;gap:12px;flex-wrap:wrap;margin:16px 0}.tot div{background:#f4efe4;padding:10px 14px;border-radius:8px}")
         .append(".tot b{display:block;font-size:22px;color:#23402f}")
         .append("table{border-collapse:collapse;width:100%}th{background:#23402f;color:#fff;text-align:left;padding:6px 8px}")
         .append("td{padding:5px 8px;border-bottom:1px solid #e3dfd4}tr.hot td{color:#d8402b;font-weight:700}")
         .append(".tag{font-size:12px;background:#fbe3df;color:#d8402b;border-radius:10px;padding:1px 8px;margin-left:6px;font-weight:600}")
         .append("</style></head><body>");
        w.append("<h1>Wildeye trigger log</h1><div class='sub'>Updated ")
         .append(CameraClock.format("yyyy-MM-dd HH:mm", CameraClock.now()))
         .append(" (camera clock). In red: triggers on their own (nothing else within 30 minutes) or between ")
         .append(EVENING_FROM + ":00 and 0" + DAY_START + ":00.</div>");
        w.append("<div class='tot'>");
        String[][] t = { { String.valueOf(events.size()), "triggers" }, { String.valueOf(c[0]), "clips recorded" },
                { String.valueOf(c[1]), "extended" }, { String.valueOf(c[2]), "ignored" }, { String.valueOf(c[4]), "stand-outs" } };
        for (String[] x : t) w.append("<div><b>").append(x[0]).append("</b>").append(x[1]).append("</div>");
        w.append("</div>");
        w.append("<h2>Clips</h2><table><tr><th>Clip</th><th>Date</th><th>Time</th><th></th></tr>");
        for (Event e : events) {
            if (!e.recorded()) continue;
            boolean hot = e.alone || e.dark;
            w.append(hot ? "<tr class='hot'>" : "<tr>")
             .append("<td>").append(esc(e.clip.length() > 0 ? e.clip : "(not found)")).append("</td><td>")
             .append(e.date).append("</td><td>").append(e.time).append("</td><td>")
             .append(hot ? "<span class='tag'>" + esc(e.flags()) + "</span>" : "").append("</td></tr>");
        }
        w.append("</table><h2>All triggers</h2><table><tr><th>#</th><th>Date</th><th>Time</th><th>Clip</th><th>Event</th></tr>");
        for (int i = 0; i < events.size(); i++) {
            Event e = events.get(i);
            boolean hot = e.alone || e.dark;
            w.append(hot ? "<tr class='hot'>" : "<tr>").append("<td>").append(String.valueOf(i + 1)).append("</td><td>")
             .append(e.date).append("</td><td>").append(e.time).append("</td><td>").append(esc(e.clip)).append("</td><td>")
             .append(esc(e.text)).append(hot ? "<span class='tag'>" + esc(e.flags()) + "</span>" : "").append("</td></tr>");
        }
        w.append("</table></body></html>");
        w.close();
    }
}
