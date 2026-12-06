package com.github.recordtimer;

import com.sony.scalar.sysutil.PlainCalendar;
import com.sony.scalar.sysutil.PlainTimeZone;
import com.sony.scalar.sysutil.TimeUtil;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.SimpleTimeZone;
import java.util.TimeZone;

/**
 * The camera's real clock (0.5).
 *
 * Android's own clock on these cameras is not set (it starts in 1970); the
 * real date, time and time zone live in Sony's TimeUtil, which is what the
 * camera menu sets. We read it once and keep the difference to Android's
 * clock, so the time keeps counting even if TimeUtil is not read again.
 */
public final class CameraClock {
    private static volatile long offset;          // camera UTC - Android clock, ms
    private static volatile TimeZone zone = TimeZone.getDefault();
    private static volatile boolean synced;
    private static volatile String status = "not read yet";

    private CameraClock() { }

    /** Re-read the camera clock. Safe to call often; logs nothing itself. */
    public static void sync() {
        try {
            PlainCalendar c = TimeUtil.getCurrentCalendar();
            PlainTimeZone tz = TimeUtil.getCurrentTimeZone();
            int offMin = tz.gmtDiff + tz.summerTimeDiff;
            // PlainCalendar holds UTC (as in OpenMemories' DateTime).
            Calendar utc = new GregorianCalendar(TimeZone.getTimeZone("GMT"));
            utc.clear();
            utc.set(c.year, c.month - 1, c.day, c.hour, c.minute, c.second);
            offset = utc.getTimeInMillis() - System.currentTimeMillis();
            zone = new SimpleTimeZone(offMin * 60 * 1000, "CAMERA");
            synced = c.year > 2000;
            status = "camera clock " + c.year + "-" + c.month + "-" + c.day + " "
                    + c.hour + ":" + c.minute + " UTC, zone " + (offMin >= 0 ? "+" : "") + offMin + " min";
        } catch (Throwable t) {
            offset = 0;
            zone = TimeZone.getDefault();
            synced = false;
            status = "camera clock unavailable: " + t;
        }
    }

    public static boolean isSynced() { return synced; }

    public static String status() { return status; }

    /** Real time now, in ms since 1970 UTC. */
    public static long now() { return System.currentTimeMillis() + offset; }

    /** A calendar set to the camera's local time now. */
    public static Calendar calendar() {
        Calendar c = new GregorianCalendar(zone);
        c.setTimeInMillis(now());
        return c;
    }

    public static TimeZone zone() { return zone; }

    public static String format(String pattern, long t) {
        SimpleDateFormat f = new SimpleDateFormat(pattern);
        f.setTimeZone(zone);
        return f.format(new Date(t));
    }
}
