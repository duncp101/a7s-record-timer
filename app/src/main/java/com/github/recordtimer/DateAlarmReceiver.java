package com.github.recordtimer;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;

/**
 * Date trigger alarms (1.2). Registered in the manifest so Android can
 * deliver them even when Wildeye isn't running (e.g. the camera is in Sony's
 * power save). Two alarms are set: "wake" one minute before the date trigger
 * (wakes the camera and opens Wildeye, no clip) and "fire" at the date
 * trigger time (starts the clip).
 */
public class DateAlarmReceiver extends BroadcastReceiver {
    public static final String EXTRA_STAGE = "wildeye_date_stage";
    public static final String STAGE_WAKE = "wake";
    public static final String STAGE_FIRE = "fire";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        String stage = intent.getStringExtra(EXTRA_STAGE);
        if (stage == null) stage = STAGE_FIRE;
        try {
            Logger.init(ctx);
            CameraClock.sync();
            Logger.log("DATE ALARM received: " + stage + " at "
                    + CameraClock.format("d MMM yyyy HH:mm:ss", CameraClock.now())
                    + (RecordTimerActivity.running != null ? " (Wildeye open)" : " (Wildeye not open: launching it)"));
        } catch (Throwable ignored) { }
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            @SuppressWarnings("deprecation")
            PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.FULL_WAKE_LOCK
                    | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "wildeye-date-" + stage);
            wl.acquire(90000);
        } catch (Throwable t) { Logger.error("date wake lock", t); }

        RecordTimerActivity a = RecordTimerActivity.running;
        if (a != null) {
            a.onDateAlarm(stage);
            return;
        }
        try {
            Intent open = new Intent(ctx, RecordTimerActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            open.putExtra(EXTRA_STAGE, stage);
            ctx.startActivity(open);
        } catch (Throwable t) {
            Logger.error("launch Wildeye for date trigger", t);
        }
    }
}
