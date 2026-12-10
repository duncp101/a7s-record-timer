package com.github.recordtimer;

import android.content.Context;
import android.os.Environment;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 2.1: Triggerlog.txt on the card root - every trigger with its date and time,
 * and totals at the top.
 *
 * Like the main log, events are first kept in the camera's internal memory
 * (the card can't be written while the recorder exists) and added to the
 * card file at safe moments: when Wildeye opens and when it closes. The card
 * file is the record: delete it (or format the card) to start a fresh log.
 */
public class TriggerLog {
    private static File pending;
    private static final Pattern EVENT =
            Pattern.compile("^\\s*\\d+\\s+(\\d{4}-\\d\\d-\\d\\d)\\s+(\\d\\d:\\d\\d:\\d\\d)\\s+(.*)$");

    public static File cardFile() {
        return new File(Environment.getExternalStorageDirectory(), "Triggerlog.txt");
    }

    public static synchronized void init(Context ctx) {
        pending = new File(ctx.getFilesDir(), "triggerlog-pending.txt");
    }

    /** Note an event. Safe at any time: writes to internal memory only. */
    public static synchronized void add(String what) {
        Logger.log("triggerlog: " + what);
        if (pending == null) return;
        try {
            long now = CameraClock.now();
            BufferedWriter w = new BufferedWriter(new FileWriter(pending, true));
            w.append(CameraClock.format("yyyy-MM-dd", now)).append('|')
             .append(CameraClock.format("HH:mm:ss", now)).append('|').append(what.replace('\n', ' '));
            w.newLine();
            w.close();
        } catch (Throwable ignored) { }
    }

    /** Merge pending events into Triggerlog.txt. Only call when no recorder exists. */
    public static synchronized void writeToCard() {
        try {
            File card = cardFile();
            List<String[]> events = new ArrayList<String[]>();
            if (card.exists()) {
                BufferedReader r = new BufferedReader(new FileReader(card));
                String line;
                while ((line = r.readLine()) != null) {
                    Matcher m = EVENT.matcher(line);
                    if (m.matches()) events.add(new String[] { m.group(1), m.group(2), m.group(3).trim() });
                }
                r.close();
            }
            int added = 0;
            if (pending != null && pending.exists()) {
                BufferedReader r = new BufferedReader(new FileReader(pending));
                String line;
                while ((line = r.readLine()) != null) {
                    String[] p = line.split("\\|", 3);
                    if (p.length == 3) { events.add(p); added++; }
                }
                r.close();
            }
            if (added == 0 && card.exists()) return;

            int recorded = 0, extended = 0, ignored = 0, other = 0;
            for (String[] e : events) {
                if (e[2].startsWith("Recorded")) recorded++;
                else if (e[2].startsWith("Extended")) extended++;
                else if (e[2].startsWith("Ignored")) ignored++;
                else other++;
            }
            long now = CameraClock.now();
            BufferedWriter w = new BufferedWriter(new FileWriter(card, false));
            w.append("WILDEYE TRIGGER LOG"); w.newLine();
            w.append("Updated ").append(CameraClock.format("yyyy-MM-dd HH:mm", now))
             .append(" (camera clock). Delete this file to start a new log."); w.newLine();
            w.newLine();
            w.append("Triggers: ").append(String.valueOf(events.size())); w.newLine();
            w.append("  Clips recorded:   ").append(String.valueOf(recorded)); w.newLine();
            w.append("  Clips extended:   ").append(String.valueOf(extended)); w.newLine();
            w.append("  Ignored (window/delay): ").append(String.valueOf(ignored)); w.newLine();
            if (other > 0) { w.append("  Failed to record: ").append(String.valueOf(other)); w.newLine(); }
            if (!events.isEmpty()) {
                w.append("First: ").append(events.get(0)[0]).append(' ').append(events.get(0)[1]);
                String[] last = events.get(events.size() - 1);
                w.append("   Last: ").append(last[0]).append(' ').append(last[1]); w.newLine();
            }
            w.newLine();
            w.append("   #  Date        Time      Event"); w.newLine();
            for (int i = 0; i < events.size(); i++) {
                String n = String.valueOf(i + 1);
                while (n.length() < 4) n = " " + n;
                String[] e = events.get(i);
                w.append(n).append("  ").append(e[0]).append("  ").append(e[1]).append("  ").append(e[2]);
                w.newLine();
            }
            if (events.isEmpty()) { w.append("   (no triggers yet)"); w.newLine(); }
            w.close();
            if (pending != null) pending.delete();
        } catch (Throwable t) {
            Logger.error("trigger log to card", t);
        }
    }
}
