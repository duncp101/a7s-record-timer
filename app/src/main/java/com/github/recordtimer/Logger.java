package com.github.recordtimer;

import android.os.Environment;
import android.util.Log;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Writes a plain-text log to the root of the memory card (RECTIMER.TXT)
 * so problems on the camera can be read on a computer.
 * Pattern adapted from BetterManual's Logger (MIT).
 */
public class Logger {
    private static final SimpleDateFormat TIME = new SimpleDateFormat("HH:mm:ss.SSS");

    public static File getFile() {
        return new File(Environment.getExternalStorageDirectory(), "RECTIMER.TXT");
    }

    public static synchronized void log(String msg) {
        Log.i("RecordTimer", msg);
        try {
            File f = getFile();
            if (f.getParentFile() != null) f.getParentFile().mkdirs();
            BufferedWriter w = new BufferedWriter(new FileWriter(f, true));
            w.append(TIME.format(new Date())).append(' ').append(msg);
            w.newLine();
            w.close();
        } catch (Throwable ignored) { }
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
