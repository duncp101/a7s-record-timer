package com.github.recordtimer;

import android.content.Context;
import android.os.Environment;
import android.util.Log;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Log for debugging on the camera.
 *
 * While the app runs, lines go to the camera's INTERNAL memory, never the
 * memory card: once the video recorder is prepared it takes over the card,
 * and writing to the card from the app then blocks forever (v0.2/v0.3 froze).
 *
 * The internal log is copied to WildEye.txt on the card (RECTIMER.TXT before 2.1) at safe moments:
 * when the app starts (before the recorder exists - this also rescues the
 * log of a session that ended with the battery pulled) and when it closes
 * (after the recorder is released).
 */
public class Logger {
    private static final SimpleDateFormat TIME = new SimpleDateFormat("HH:mm:ss.SSS");
    private static File internal;

    public static File cardFile() {
        return new File(Environment.getExternalStorageDirectory(), "WildEye.txt");
    }

    public static synchronized void init(Context ctx) {
        internal = new File(ctx.getFilesDir(), "rectimer-log.txt");
    }

    public static synchronized void log(String msg) {
        Log.i("RecordTimer", msg);
        if (internal == null) return;
        try {
            BufferedWriter w = new BufferedWriter(new FileWriter(internal, true));
            w.append(CameraClock.format("HH:mm:ss.SSS", CameraClock.now())).append(' ').append(msg);
            w.newLine();
            w.close();
        } catch (Throwable ignored) { }
    }

    /** Append the internal log to the card and clear it. Only call when no recorder exists. */
    public static synchronized void copyToCard(String header) {
        if (internal == null || !internal.exists() || internal.length() == 0) return;
        try {
            BufferedReader r = new BufferedReader(new FileReader(internal));
            BufferedWriter w = new BufferedWriter(new FileWriter(cardFile(), true));
            w.append("---- ").append(header).append(" ----");
            w.newLine();
            String line;
            while ((line = r.readLine()) != null) {
                w.append(line);
                w.newLine();
            }
            r.close();
            w.close();
            internal.delete();
        } catch (Throwable t) {
            Log.e("RecordTimer", "copy log to card failed", t);
        }
    }

    public static void error(String what, Throwable t) {
        log("ERROR " + what + ": " + stack(t));
    }

    public static String stack(Throwable t) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        t.printStackTrace(pw);
        pw.close();
        return sw.toString();
    }

    /** Short one-line description for the screen. */
    public static String brief(Throwable t) {
        String s = t.getClass().getSimpleName();
        if (t.getMessage() != null) s += ": " + t.getMessage();
        return s;
    }
}
