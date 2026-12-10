package com.github.recordtimer;

import android.app.Activity;
import android.content.Context;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.os.PowerManager;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.util.Pair;
import android.widget.TextView;

import com.sony.scalar.hardware.CameraEx;
import com.sony.scalar.hardware.avio.DisplayManager;
import com.sony.scalar.media.MediaRecorder;
import com.sony.scalar.provider.AvindexStore;
import com.sony.scalar.sysutil.ScalarInput;
import com.sony.scalar.sysutil.didep.Gpelibrary;

/**
 * Record Timer: a PlayMemories-style camera app for the Sony A7S (ILCE-7S)
 * and, from 1.7, the A7S II (ILCE-7SM2): one build, model detected at start.
 *
 * A wired remote (or any button you teach it) starts a video clip; the app
 * stops the clip after the length set in its own menu. It can bring itself
 * back after the camera's auto power-off and start a clip on wake-up.
 *
 * Recording uses the same com.sony.scalar.media.MediaRecorder calls as
 * Sony's own first-party camera apps (VideoSource 1, external media,
 * setCamera, prepare, start/stop).
 *
 * Auto power-off and resume handling adapted from BetterManual's
 * BaseActivity (MIT licence, (c) 2016 Martin Tofall).
 */
public class RecordTimerActivity extends Activity implements SurfaceHolder.Callback {
    private static final String TAG = "RecordTimer";

    // ---- states -----------------------------------------------------------
    private static final int IDLE = 0, STARTING = 1, RECORDING = 2, STOPPING = 3;

    // ---- settings ---------------------------------------------------------
    private static final int[] LENGTHS = {
            5, 10, 15, 20, 30, 45, 60, 90, 120, 180, 300, 600, 900, 1200, 1790 };
    private static final int[] SLEEP_AFTER = { 0, 30 }; // (pre-0.8) camera trap off / on
    /** 0.8: choosable countdown before the camera trap sleeps. */
    private static final int[] SLEEP_TIMES = { 10, 15, 20, 30, 45, 60, 90, 120, 180, 300, 600 };
    private int sleepTimeIndex = 3; // 30 s
    private static final String[] RETRIGGER = { "Stop early", "Extend clip", "Ignore" };
    private static final int RT_STOP = 0, RT_EXTEND = 1, RT_IGNORE = 2;

    private static final int[] DEFAULT_TRIGGERS = {
            ScalarInput.ISV_KEY_STASTOP,      // camera MOVIE button
            ScalarInput.ISV_KEY_LANC_RECSTOP, // wired remote REC/STOP
            ScalarInput.ISV_KEY_LANC_STASTOP, // wired remote START/STOP
            ScalarInput.ISV_KEY_S1_1,         // 2.0: half press (camera, cable release or Sentinel)
            ScalarInput.ISV_KEY_S2 };         // full press (camera or cable release)

    // Main menu
    private static final int ROW_LENGTH = 0, ROW_RETRIGGER = 1, ROW_SLEEP = 2, ROW_SLEEPTIME = 3, ROW_ADVANCED = 4, ROWS = 5;
    // Advanced menu
    // 1.8: the date trigger is gone from the menu (the Wild Eye Sentinel does
    // dates now, and can wake the camera from Sony's power save, which the
    // camera's own clock can't). A_DATE is kept only so old code compiles; no
    // row ever has that number.
    private static final int A_WIN1 = 0, A_WIN2 = 1, A_DELAY = 2,
            A_WAKE = 3, A_LEARN = 4, A_RESET = 5, A_BACK = 6, A_ROWS = 7, A_DATE = -1;

    // Delay Between Shots, seconds (0 = off)
    private static final int[] DELAYS = { 0, 60, 300, 600, 900, 1800, 3600, 7200, 10800,
            14400, 21600, 28800, 36000 };

    // Editors for the time settings
    private static final int ED_NONE = 0, ED_WIN1 = 1, ED_WIN2 = 2, ED_DATE = 3;
    private static final String DATE_TRIGGER_ACTION = "com.github.recordtimer.DATE_TRIGGER";

    private static final String[] INFO = {
        "Time Window: choose the times when a half-shutter / remote input can wake the camera and record. Outside the windows, triggers are ignored. Two windows per day.",
        "Time Window 2: a second filming window in the same day (e.g. dawn and dusk).",
        "How long to wait after a clip before a half-shutter trigger can wake the camera and record again (1 min - 10 hours). Lets you capture a variety of activity across the day instead of using up all your battery and card space at once.",
        "If the camera itself powers down and is then woken: record a clip straight away, or just wait.",
        "Press ●, then press the remote / button you want to use as a trigger.",
        "Back to the default triggers: MOVIE, remote REC, remote START/STOP, shutter half or full press.",
        ""
    };

    // Keys the menu uses, so they can never be learned as triggers.
    /** Half-press (516), half-press held (517), full press (518). */
    private static final int[] SHUTTER_KEYS = { 516, 517, 518 };

    private static final int[] NAV_KEYS = {
            ScalarInput.ISV_KEY_UP, ScalarInput.ISV_KEY_DOWN, ScalarInput.ISV_KEY_LEFT,
            ScalarInput.ISV_KEY_RIGHT, ScalarInput.ISV_KEY_ENTER, ScalarInput.ISV_KEY_MENU,
            ScalarInput.ISV_KEY_DELETE, ScalarInput.ISV_KEY_SK1, ScalarInput.ISV_KEY_SK2,
            ScalarInput.ISV_KEY_PLAY };

    private SharedPreferences prefs;
    private int lengthIndex, retrigger;
    private boolean allowSleep, recordOnWake;
    private int sleepIndex;                 // index into SLEEP_AFTER
    private volatile boolean standby;       // app's own sleep: camera closed, screen dark
    private volatile long lastActivity;
    private boolean surfaceReady;
    private DisplayManager displayManager;
    private TextView sleepCover;
    private SurfaceView surfaceView;
    private volatile boolean recordAfterSurface;
    private boolean panelOff;
    private long sleepStartedAt;
    private int sleepStartPct = -1, sleepStartMv = -1;
    private int[] triggers;

    // ---- camera -----------------------------------------------------------
    private CameraEx camera;
    private MediaRecorder recorder;
    private volatile boolean recorderReady;
    private SurfaceHolder surfaceHolder;

    // ---- runtime ----------------------------------------------------------
    // All camera/recorder work and clip timing run on a background thread
    // ("handler"), so a frozen screen can never stop a clip from ending.
    // The screen is only touched from the main thread ("ui").
    private HandlerThread worker;
    private Handler handler;
    private final Handler ui = new Handler();
    private volatile int state = IDLE;
    private volatile long stopAt;          // SystemClock.elapsedRealtime() ms
    private volatile long clipStartedAt;
    private boolean menuVisible = false;
    private boolean createdNow;
    /** Wildeye counts as "resumed by power-on" if Android has been up less than this. */
    private static final int POWER_ON_WINDOW_S = 40; // 0.4: start with the menu hidden
    private boolean learning;
    /** 2.1: what set off the clip being started, for Triggerlog.txt. */
    private String triggerReason;
    private boolean recordWhenReady;
    private int row;
    private boolean advanced;   // showing the Advanced menu
    private int advRow;
    private volatile String message = "";

    private TextView cornerView, countdownView, menuView, infoView;

    // Live camera readout (as in Sony's normal live view)
    private volatile String shutterText = "", apertureText = "", isoText = "", evText = "", batteryText = "";
    private int idleTicks;

    // Latest battery values pushed by the camera (as Sony's own apps receive them)
    private volatile int battPct = -1, battMv = -1, battTemp = Integer.MIN_VALUE, battPlugged = 0;
    private volatile int battUpdates = 0;

    // Time windows (minutes after midnight), date trigger, delay between shots
    private final boolean[] winOn = new boolean[2];
    private final int[] winStart = new int[2], winEnd = new int[2];
    private volatile boolean dateOn;
    private volatile long dateTime;          // CameraClock.now() target
    private int delayIndex;
    private volatile long cooldownUntil;     // unused since 0.4 (kept for old code paths)
    // 0.4: end of the last clip (elapsedRealtime, counts through sleep).
    // The delay between shots is measured from here, so changing the delay
    // after a clip applies straight away.
    private volatile long lastClipEnd;
    private boolean firstStartRetry;
    private int editing = ED_NONE, editField;
    private boolean edOn;
    private int edStart, edEnd;
    private Calendar edCal;
    private boolean dateReceiverRegistered;
    private PendingIntent dateAlarm;          // (pre-1.2, unused)
    private PendingIntent dateWakeAlarm, dateFireAlarm;
    /** 1.2: the Wildeye screen that is open right now, or null. */
    static volatile RecordTimerActivity running;
    /** How long before the date trigger the "wake" alarm goes off. */
    private static final long DATE_WAKE_EARLY_MS = 10000;
    /** Within this long before the date trigger, Wildeye stays awake. */
    private static final long DATE_HOLD_MS = 150000;
    private long sleepStartUptime;
    private boolean battRegistered;

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        public void onReceive(Context c, Intent b) {
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int pct = scale > 0 && level >= 0 ? level * 100 / scale : -1;
            int mv = b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
            int temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
            boolean changed = pct != battPct || mv != battMv;
            battPct = pct; battMv = mv; battTemp = temp;
            battPlugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            battUpdates++;
            // Asleep: only remember the values; nothing is written until wake-up.
            if (changed && !standby) {
                Logger.log("BATTERY update from camera: " + pct + "% " + mv + "mV level=" + level + "/" + scale
                        + (battPlugged != 0 ? " PLUGGED-IN" : "") + " (update #" + battUpdates + ")");
                updateBatteryText();
                refresh();
            }
        }
    };

    // ======================================================================
    // Lifecycle
    // ======================================================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        createdNow = true;
        installCrashLogger();
        Logger.init(this);
        TriggerLog.init(this);
        CameraClock.sync();
        worker = new HandlerThread("recorder");
        worker.start();
        handler = new Handler(worker.getLooper());
        // Rescue the log of a previous session (e.g. ended by pulling the battery).
        Logger.copyToCard("previous session");
        TriggerLog.writeToCard();
        String ver = "?";
        try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Throwable ignored) { }
        Logger.log("==== Wildeye " + ver + " start, " + CameraModel.describe() + ", " + CameraClock.format("d MMM yyyy", CameraClock.now()));
        if (CameraModel.hasInternal4K()) Logger.log("a7S II: clip format follows the camera's movie menu (choose XAVC S 4K for internal 4K)");
        Logger.log(CameraClock.status());
        prefs = getSharedPreferences("settings", Context.MODE_PRIVATE);
        loadSettings();
        cancelDateAlarm();   // 1.8: clear any date alarm left by an older version

        FrameLayout root = new FrameLayout(this);
        SurfaceView surface = new SurfaceView(this);
        surfaceView = surface;
        root.addView(surface, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.FILL_PARENT));

        // Top-left corner: "Wildeye" and the status
        cornerView = makeText(18, Gravity.LEFT);
        root.addView(cornerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.LEFT));

        // Top-right corner: camera trap countdown
        countdownView = makeText(18, Gravity.RIGHT);
        countdownView.setTextColor(0xFFF2A83B);
        root.addView(countdownView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.RIGHT));

        // Bottom: menu, then the camera's own settings bar
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        menuView = makeText(15, Gravity.LEFT);
        bottom.addView(menuView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        infoView = makeText(17, Gravity.CENTER);
        infoView.setBackgroundColor(0xCC000000);
        bottom.addView(infoView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(bottom, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));

        sleepCover = new TextView(this);
        sleepCover.setBackgroundColor(Color.BLACK);
        sleepCover.setTextColor(Color.BLACK);
        sleepCover.setTextSize(14);
        sleepCover.setGravity(Gravity.CENTER);
        sleepCover.setText("Wildeye is sleeping\nremote / MOVIE = record, other buttons = wake");
        sleepCover.setVisibility(View.GONE);
        root.addView(sleepCover, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.FILL_PARENT));

        setContentView(root);
        surfaceHolder = surface.getHolder();
        surfaceHolder.setType(SurfaceHolder.SURFACE_TYPE_PUSH_BUFFERS);
    }

    private TextView makeText(int size, int gravity) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        t.setBackgroundColor(0x99000000);
        t.setGravity(gravity);
        t.setPadding(12, 6, 12, 6);
        return t;
    }

    @Override
    protected void onResume() {
        super.onResume();
        Logger.log("onResume");
        CameraClock.sync();
        setColorDepth(false); // RGBA4444, as Sony's apps use while shooting
        try { notifyAppInfo(); } catch (Throwable t) { Logger.error("notifyAppInfo", t); }

        // If we were open when the camera went to sleep, this resume is the
        // camera waking up again (the user exits with the trash button,
        // which clears the flag).
        // 0.7: only record straight away if the camera has just been switched
        // on (or woken) with Wildeye left open - not when you open Wildeye
        // yourself from the app menu.
        boolean leftOpen = prefs.getBoolean("open", false);
        long upSec = SystemClock.uptimeMillis() / 1000;
        boolean justPoweredOn = upSec < POWER_ON_WINDOW_S;
        boolean returning = !createdNow;
        // 0.9: the A7S doesn't restart Android when switched off; it suspends
        // it. While suspended the "elapsed" clock runs on and the "uptime"
        // clock stops, so a jump in their difference since Wildeye was paused
        // means the camera was switched off (or slept) in between.
        long gapNow = SystemClock.elapsedRealtime() - SystemClock.uptimeMillis();
        long offMs = gapNow - prefs.getLong("pauseGap", gapNow);
        boolean wasOff = offMs > 3000;
        // 1.0: record on start-up only if Wildeye's sleep countdown had
        // finished (the camera trap was asleep) when the camera went into
        // Sony's power save or was switched off. Any button that wakes the
        // camera then starts a clip (subject to windows/delay/date).
        boolean trapAsleep = prefs.getBoolean("trapAsleep", false);
        // 1.9: a clip on start-up needs BOTH the trap to have been asleep AND
        // the camera to have brought Wildeye back (a wake / power-on intent,
        // or Wildeye still open across a power-off). Opening Wildeye yourself
        // never records, even if it was closed while the trap was asleep.
        boolean cameraWake = startedByCameraWake(getIntent()) || (returning && wasOff);
        boolean wokeUp = trapAsleep && cameraWake;
        // 1.2: opened by a date trigger alarm?
        String dateStage = null;
        try {
            dateStage = getIntent() == null ? null : getIntent().getStringExtra(DateAlarmReceiver.EXTRA_STAGE);
            if (dateStage != null) getIntent().removeExtra(DateAlarmReceiver.EXTRA_STAGE);
        } catch (Throwable ignored) { }
        if (dateStage != null) {
            wokeUp = false; // the date trigger decides, not the wake-up
            Logger.log("opened by date trigger alarm: " + dateStage);
        }
        try {
            Intent in = getIntent();
            Logger.log("start type: leftOpen=" + leftOpen + " fresh=" + createdNow + " trapAsleep=" + trapAsleep + " cameraWake=" + cameraWake + " uptime=" + upSec + "s cameraOffFor=" + (offMs / 1000) + "s"
                    + " -> " + (wokeUp ? "camera woke/powered on: record" : "opened by you: no clip")
                    + " | intent " + (in == null ? "-" : in.getAction() + " flags=" + Integer.toHexString(in.getFlags())
                    + " extras=" + extrasText(in)));
        } catch (Throwable t) { Logger.error("start type", t); }
        createdNow = false;
        try {
            Intent in = getIntent();
            if (in != null) { in.removeExtra("param_boot_factor"); in.removeExtra("param_from_arbiter"); }
        } catch (Throwable ignored) { }
        prefs.edit().putBoolean("open", true).putBoolean("trapAsleep", false).commit();
        recordWhenReady = wokeUp && allowSleep && recordOnWake && triggerBlockedReason() == null;
        if (wokeUp) message = recordWhenReady ? "Woke up: starting clip" : "Woke up: ready";
        if (dateStage != null) {
            boolean due = dateOn && CameraClock.now() >= dateTime - 2000;
            if (DateAlarmReceiver.STAGE_FIRE.equals(dateStage) || due) {
                if (dateOn) {
                    markDateFired();
                    recordWhenReady = true;
                    message = "Date trigger: starting clip";
                }
            } else {
                message = "Woken for date trigger at " + CameraClock.format("HH:mm", dateTime);
            }
        }

        standby = false;
        sleepCover.setVisibility(View.GONE);
        surfaceView.setVisibility(View.VISIBLE); // 1.0: may still be hidden from Wildeye's sleep
        try { displayManager = new DisplayManager(); } catch (Throwable t) { Logger.error("display manager", t); }
        setSavingBattery(false);
        lastActivity = SystemClock.elapsedRealtime();
        // 1.4: woken from Sony's sleep but the trigger is blocked (delay,
        // time window, date trigger): go straight back to sleep.
        String blockedNow = triggerBlockedReason();
        if (wokeUp && !recordWhenReady && blockedNow != null && allowSleep) {
            // 1.6: stay dark: no camera, no live view, screen off, straight
            // back into Wildeye's sleep so Sony's power save returns ~10 s later.
            Logger.log("woke from Sony sleep but " + blockedNow + ": straight back to sleep (screen kept dark)");
            message = "Not recording: " + blockedNow;
            quickSleep = true;
            sleepCover.setVisibility(View.VISIBLE);
            surfaceView.setVisibility(View.GONE);
            try { setPanel(false); } catch (Throwable t) { Logger.error("panel off", t); }
        }
        if (!quickSleep) {
            openCamera();
            setupCameraInfo();
        }
        try {
            Logger.log("mode dial status=" + ScalarInput.getKeyStatus(ScalarInput.ISV_KEY_MODE_DIAL).status);
        } catch (Throwable t) { Logger.error("mode dial", t); }
        surfaceHolder.addCallback(this);
        try { applyAutoPowerOff(); } catch (Throwable t) { Logger.error("auto power off", t); }
        refresh();
        try {
            Intent first = registerReceiver(batteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            battRegistered = true;
            if (first != null) batteryReceiver.onReceive(this, first);
        } catch (Throwable t) {
            Logger.error("battery receiver", t);
        }
        try {
            registerReceiver(dateReceiver, new IntentFilter(DATE_TRIGGER_ACTION));
            dateReceiverRegistered = true;
        } catch (Throwable t) { Logger.error("date receiver", t); }
        scheduleDateAlarm();
        running = this; // 1.2
        logBattery("app opened");
        Logger.log("clock now " + fmtDate(CameraClock.now()) + (CameraClock.isSynced() ? "" : " (CAMERA CLOCK NOT READ - set date/time in the camera menu)"));
        if (!quickSleep) PowerDiag.logSystemInfo();
        startTimers();
        if (quickSleep) {
            quickSleep = false;
            ui.post(new Runnable() { public void run() { if (!standby && state == IDLE) enterStandby(); } });
        }
    }

    /** 1.6: woken by a blocked trigger: go back to sleep without starting the camera. */
    private boolean quickSleep;

    // ======================================================================
    // Battery logging (one line a minute, plus at every state change)
    // ======================================================================

    private final Runnable batteryLog = new Runnable() {
        public void run() {
            if (standby) return;
            logBattery("every minute");
            ui.postDelayed(this, 60000);
        }
    };

    private String powerState() {
        if (state == RECORDING || state == STARTING) return "RECORDING";
        return standby ? "ASLEEP" : "AWAKE";
    }

    /** {percent, millivolts}; -1 where unknown. */
    private int[] readBattery() {
        if (battUpdates > 0) return new int[] { battPct, battMv };
        int[] r = { -1, -1 };
        try {
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                if (scale > 0 && level >= 0) r[0] = level * 100 / scale;
                r[1] = b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
            }
        } catch (Throwable t) {
            Logger.error("battery read", t);
        }
        return r;
    }

    private void stopTimers() {
        handler.removeCallbacks(heartbeat);
        ui.removeCallbacks(uiHeartbeat);
        ui.removeCallbacks(idleCheck);
        ui.removeCallbacks(batteryLog);
    }

    private void startTimers() {
        stopTimers();
        handler.postDelayed(heartbeat, 3000);
        ui.postDelayed(uiHeartbeat, 4500);
        ui.postDelayed(idleCheck, 1000);
        ui.postDelayed(batteryLog, 60000);
    }

    /** Called on waking (or closing while asleep): how much battery the sleep used. */
    private void sleepReport() {
        if (sleepStartedAt == 0) return;
        Logger.log("battery updates received from camera so far: " + battUpdates
                + " (if this never rises, the camera is not reporting real battery levels)");
        long ms = SystemClock.elapsedRealtime() - sleepStartedAt;
        long awakeMs = SystemClock.uptimeMillis() - sleepStartUptime;
        if (ms > 0) {
            long deepMs = Math.max(0, ms - awakeMs);
            Logger.log(String.format("PROCESSOR during sleep: deep sleep %s of %s (%.0f%%), awake %s",
                    fmt(deepMs / 1000), fmt(ms / 1000), deepMs * 100.0 / ms, fmt(awakeMs / 1000)));
        }
        sleepStartedAt = 0;
        int[] now = readBattery();
        double hours = ms / 3600000.0;
        StringBuilder r = new StringBuilder("SLEEP REPORT: asleep ").append(fmt(ms / 1000));
        String screen = "Slept " + fmt(ms / 1000);
        if (sleepStartPct >= 0 && now[0] >= 0) {
            int used = sleepStartPct - now[0];
            r.append(", battery ").append(sleepStartPct).append("% -> ").append(now[0])
             .append("% (used ").append(used).append("%)");
            screen += ", used " + used + "%";
            if (hours >= 0.25 && used > 0) {
                double perHour = used / hours;
                r.append(String.format(", about %.1f%%/hour, a full battery would last about %.0f hours asleep",
                        perHour, 100.0 / perHour));
                screen += String.format(" (%.1f%%/h)", perHour);
            } else if (hours < 0.25) {
                r.append(" (too short to estimate a rate - sleep 15 min or more)");
            }
        }
        if (sleepStartMv > 0 && now[1] > 0) {
            r.append(", voltage ").append(sleepStartMv).append(" -> ").append(now[1])
             .append("mV (").append(now[1] - sleepStartMv).append("mV)");
        }
        Logger.log(r.toString());
        message = screen;
    }

    private void logBattery(String why) {
        if (battUpdates > 0) {
            StringBuilder sb = new StringBuilder("BATTERY ");
            sb.append(battPct >= 0 ? battPct + "%" : "?%");
            if (battMv > 0) sb.append(" ").append(battMv).append("mV");
            if (battTemp != Integer.MIN_VALUE) sb.append(" ").append(battTemp / 10.0).append("C");
            if (battPlugged != 0) sb.append(" PLUGGED-IN");
            sb.append(" state=").append(powerState()).append(" updates=").append(battUpdates)
              .append(" (").append(why).append(")");
            Logger.log(sb.toString());
            return;
        }
        try {
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b == null) { Logger.log("BATTERY unavailable (" + why + ")"); return; }
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int mv = b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
            int temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
            int plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            StringBuilder sb = new StringBuilder("BATTERY ");
            sb.append(scale > 0 && level >= 0 ? (level * 100 / scale) + "%" : "?%");
            if (mv > 0) sb.append(" ").append(mv).append("mV");
            if (temp != Integer.MIN_VALUE) sb.append(" ").append(temp / 10.0).append("C");
            if (plugged != 0) sb.append(" PLUGGED-IN");
            sb.append(" state=").append(powerState()).append(" (").append(why).append(")");
            Logger.log(sb.toString());
        } catch (Throwable t) {
            Logger.error("battery read", t);
        }
    }

    private void openCamera() {
        camera = null;
        try {
            Logger.log("step 1: open camera in movie mode");
            CameraEx.OpenOptions opts = new CameraEx.OpenOptions();
            opts.setRecordingMode(1); // 1 = movie
            // 0.4: keep the camera's own shooting settings (mode, shutter,
            // aperture, ISO) instead of a fresh session.
            try { opts.setInheritSetting(true); }
            catch (Throwable t) { Logger.error("inherit settings", t); }
            camera = CameraEx.open(0, opts);
            Logger.log("step 1: ok");
        } catch (Throwable t) {
            Logger.error("open camera (movie mode)", t);
            message = "Open (movie) failed: " + Logger.brief(t);
        }
        if (camera == null) {
            try {
                Logger.log("step 1b: open camera with default options");
                camera = CameraEx.open(0, null);
                Logger.log("step 1b: ok");
            } catch (Throwable t) {
                Logger.error("open camera (default)", t);
                message = "Could not open camera: " + Logger.brief(t);
            }
        }
    }

    // ======================================================================
    // Time windows, date trigger, delay between shots
    // ======================================================================

    /** null if a trigger may record now, otherwise the reason it is ignored. */
    private String triggerBlockedReason() {
        if (dateOn && dateTime > CameraClock.now()) {
            return "waiting for date trigger (" + fmtDate(dateTime) + ")";
        }
        // 1.4: measured on the camera's clock and saved, so the delay survives
        // Wildeye restarting after Sony's power save.
        long rest = lastClipEnd > 0 && DELAYS[delayIndex] > 0
                ? lastClipEnd + DELAYS[delayIndex] * 1000L - CameraClock.now() : 0;
        if (rest > 0) return "resting, next shot in " + fmtDelay((int) (rest / 1000) + 1);
        if (winOn[0] || winOn[1]) {
            Calendar c = CameraClock.calendar();
            int now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
            boolean inside = false;
            for (int i = 0; i < 2; i++) if (winOn[i] && inWindow(now, winStart[i], winEnd[i])) inside = true;
            if (!inside) return "outside time window (" + hhmm(now) + ")";
        }
        return null;
    }

    private static boolean inWindow(int now, int start, int end) {
        if (start == end) return true;                          // whole day
        if (start < end) return now >= start && now < end;
        return now >= start || now < end;                       // crosses midnight
    }

    private static String hhmm(int minutes) {
        return String.format("%02d:%02d", (minutes / 60) % 24, minutes % 60);
    }

    private static String fmtDate(long t) {
        return t <= 0 ? "-" : CameraClock.format("d MMM yyyy HH:mm", t);
    }

    private static String fmtDelay(int secs) {
        if (secs <= 0) return "Off";
        if (secs < 3600) return (secs + 59) / 60 + " min";
        int h = secs / 3600, m = (secs % 3600) / 60;
        return m == 0 ? h + " h" : h + " h " + m + " min";
    }

    private final BroadcastReceiver dateReceiver = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) {
            CameraClock.sync();
            try {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wildeye-date").acquire(120000);
            } catch (Throwable t) { Logger.error("wake lock", t); }
            if (!dateOn) return;
            markDateFired();
            if (standby) {
                exitStandby(true);
            } else {
                lastActivity = SystemClock.elapsedRealtime();
                handler.post(new Runnable() { public void run() { if (state == IDLE) startClip(); } });
            }
        }
    };

    private void scheduleDateAlarm() {
        try {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            makeDateAlarms();
            am.cancel(dateWakeAlarm);
            am.cancel(dateFireAlarm);
            ui.removeCallbacks(dateBackup);
            if (dateOn && dateTime > CameraClock.now()) {
                // 0.5: timed on the elapsed clock, which runs through sleep and does
                // not depend on Android's (unset) wall clock.
                // 1.2: two alarms to Wildeye's manifest receiver, so they work
                // even in Sony's power save: "wake" 1 min early (opens Wildeye,
                // no clip), then "fire" at the time (starts the clip).
                long wait = dateTime - CameraClock.now();
                long nowEl = SystemClock.elapsedRealtime();
                if (wait > DATE_WAKE_EARLY_MS + 2000) {
                    am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, nowEl + wait - DATE_WAKE_EARLY_MS, dateWakeAlarm);
                }
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, nowEl + wait, dateFireAlarm);
                // Backup while Wildeye is open (Wildeye's own sleep included).
                ui.postDelayed(dateBackup, wait);
                Logger.log("date trigger alarms set: wake " + fmtDate(dateTime - DATE_WAKE_EARLY_MS)
                        + ", record " + fmtDate(dateTime));
            } else if (dateOn) {
                Logger.log("date trigger time has passed (" + fmtDate(dateTime) + "), turned off");
                dateOn = false;
                saveSettings();
            }
        } catch (Throwable t) {
            Logger.error("date alarm", t);
        }
    }

    private void cancelDateAlarm() {
        try {
            makeDateAlarms();
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            am.cancel(dateWakeAlarm);
            am.cancel(dateFireAlarm);
            ui.removeCallbacks(dateBackup);
        } catch (Throwable ignored) { }
    }

    private void makeDateAlarms() {
        if (dateWakeAlarm == null) {
            Intent w = new Intent(this, DateAlarmReceiver.class);
            w.putExtra(DateAlarmReceiver.EXTRA_STAGE, DateAlarmReceiver.STAGE_WAKE);
            dateWakeAlarm = PendingIntent.getBroadcast(this, 1, w, PendingIntent.FLAG_UPDATE_CURRENT);
            Intent f = new Intent(this, DateAlarmReceiver.class);
            f.putExtra(DateAlarmReceiver.EXTRA_STAGE, DateAlarmReceiver.STAGE_FIRE);
            dateFireAlarm = PendingIntent.getBroadcast(this, 2, f, PendingIntent.FLAG_UPDATE_CURRENT);
        }
    }

    private final Runnable dateBackup = new Runnable() {
        public void run() { onDateAlarm(DateAlarmReceiver.STAGE_FIRE); }
    };

    private void markDateFired() {
        Logger.log("DATE TRIGGER fired at " + fmtDate(CameraClock.now()) + " (set for " + fmtDate(dateTime) + ")");
        dateOn = false;
        saveSettings();
        cancelDateAlarm();
    }

    /** 1.2: a date alarm arrived while Wildeye is open. Called from the receiver. */
    void onDateAlarm(final String stage) {
        ui.post(new Runnable() {
            public void run() {
                if (!dateOn) return; // already fired
                CameraClock.sync();
                lastActivity = SystemClock.elapsedRealtime();
                if (DateAlarmReceiver.STAGE_WAKE.equals(stage)) {
                    Logger.log("date trigger: waking up, clip at " + CameraClock.format("HH:mm", dateTime));
                    message = "Date trigger at " + CameraClock.format("HH:mm", dateTime);
                    if (standby) exitStandby(false);
                    applyAutoPowerOff();
                    refresh();
                    return;
                }
                markDateFired();
                if (standby) {
                    exitStandby(true);
                } else {
                    handler.post(new Runnable() { public void run() { if (state == IDLE) startClip(); } });
                }
            }
        });
    }

    /** True in the last couple of minutes before a date trigger: stay awake. */
    private boolean dateDueSoon() {
        return dateOn && dateTime - CameraClock.now() < DATE_HOLD_MS;
    }

    // ======================================================================
    // Camera settings readout
    // ======================================================================

    private void setupCameraInfo() {
        if (camera == null) return;
        readExposure();
        Logger.log("camera settings: " + shutterText + " " + apertureText + " " + isoText + " EV " + evText);
        setupExposureListeners();
    }

    // ======================================================================
    // Dials (0.4): front = shutter, rear = aperture, other wheel = ISO
    // ======================================================================

    private boolean handleDial(int sc) {
        int what, dir;
        switch (sc) {
            case ScalarInput.ISV_DIAL_1_CLOCKWISE: what = 0; dir = +1; break;
            case ScalarInput.ISV_DIAL_1_COUNTERCW: what = 0; dir = -1; break;
            case ScalarInput.ISV_DIAL_3_CLOCKWISE: what = 1; dir = +1; break;
            case ScalarInput.ISV_DIAL_3_COUNTERCW: what = 1; dir = -1; break;
            case ScalarInput.ISV_DIAL_2_CLOCKWISE:
            case ScalarInput.ISV_DIAL_KURU_CLOCKWISE: what = 2; dir = +1; break;
            case ScalarInput.ISV_DIAL_2_COUNTERCW:
            case ScalarInput.ISV_DIAL_KURU_COUNTERCW: what = 2; dir = -1; break;
            case ScalarInput.ISV_KEY_EV_COMPENSATION:
                // The EV dial is read by the camera itself; just update the readout.
                readExposure();
                refresh();
                return true;
            default:
                return false;
        }
        if (camera == null) return true;
        if (state != IDLE) { message = "Settings locked while recording"; refresh(); return true; }
        String name = what == 0 ? "shutter" : what == 1 ? "aperture" : "ISO";
        try {
            if (what == 0) {
                // Turning clockwise = faster shutter, as on the camera.
                if (dir > 0) camera.decrementShutterSpeed(); else camera.incrementShutterSpeed();
            } else if (what == 1) {
                if (dir > 0) camera.incrementAperture(); else camera.decrementAperture();
            } else {
                stepIso(dir);
            }
            message = "";
        } catch (Throwable t) {
            Logger.error("dial " + name, t);
            message = "Can't change " + name + " in this mode (use M on the mode dial)";
        }
        readExposure();
        Logger.log("dial " + sc + " -> " + name + " " + (dir > 0 ? "+" : "-") + " now "
                + shutterText + " " + apertureText + " " + isoText);
        refresh();
        return true;
    }

    private void stepIso(int dir) {
        Camera cam = camera.getNormalCamera();
        Camera.Parameters p = cam.getParameters();
        CameraEx.ParametersModifier m = camera.createParametersModifier(p);
        List<?> list = m.getSupportedISOSensitivities();
        if (list == null || list.isEmpty()) throw new RuntimeException("no ISO list");
        int cur = m.getISOSensitivity();
        int idx = 0;
        for (int i = 0; i < list.size(); i++) {
            if (toInt(list.get(i)) == cur) { idx = i; break; }
        }
        idx = clamp(idx + dir, 0, list.size() - 1);
        m.setISOSensitivity(toInt(list.get(idx)));
        cam.setParameters(p);
    }

    private static int toInt(Object o) {
        if (o instanceof Integer) return (Integer) o;
        try { return Integer.parseInt(String.valueOf(o)); } catch (Throwable t) { return -1; }
    }

    private void readExposure() {
        if (camera == null) return;
        try {
            Camera.Parameters p = camera.getNormalCamera().getParameters();
            CameraEx.ParametersModifier m = camera.createParametersModifier(p);
            try {
                Pair<Integer, Integer> sp = m.getShutterSpeed();
                shutterText = formatShutter(sp.first, sp.second);
            } catch (Throwable ignored) { }
            try {
                int a = m.getAperture();
                apertureText = a > 0 ? String.format("F%.1f", a / 100.0f) : "";
            } catch (Throwable ignored) { }
            try {
                int iso = m.getISOSensitivity();
                isoText = iso > 0 ? "ISO " + iso : "ISO AUTO";
            } catch (Throwable ignored) { }
            try {
                float ev = p.getExposureCompensation() * p.getExposureCompensationStep();
                evText = (ev > 0 ? "+" : ev < 0 ? "" : "±") + String.format("%.1f", ev);
            } catch (Throwable ignored) { }
        } catch (Throwable t) {
            Logger.error("read camera settings", t);
        }
    }

    private void setupExposureListeners() {
        try {
            camera.setShutterSpeedChangeListener(new CameraEx.ShutterSpeedChangeListener() {
                public void onShutterSpeedChange(CameraEx.ShutterSpeedInfo i, CameraEx c) {
                    shutterText = formatShutter(i.currentShutterSpeed_n, i.currentShutterSpeed_d);
                    refresh();
                }
            });
            camera.setApertureChangeListener(new CameraEx.ApertureChangeListener() {
                public void onApertureChange(CameraEx.ApertureInfo i, CameraEx c) {
                    apertureText = i.currentAperture > 0 ? String.format("F%.1f", i.currentAperture / 100.0f) : "";
                    refresh();
                }
            });
            camera.setAutoISOSensitivityListener(new CameraEx.AutoISOSensitivityListener() {
                public void onChanged(int iso, CameraEx c) {
                    isoText = "ISO " + iso;
                    refresh();
                }
            });
        } catch (Throwable t) {
            Logger.error("camera setting listeners", t);
        }
        updateBatteryText();
    }

    private static String formatShutter(int n, int d) {
        if (n == 1 && d != 1 && d != 2) return n + "/" + d;
        if (d == 1) return n == 65535 ? "BULB" : n + "\"";
        return String.format("%.1f\"", (float) n / d);
    }

    private void updateBatteryText() {
        int[] b = readBattery();
        batteryText = b[0] >= 0 ? "BATT " + b[0] + "%" : "";
    }

    private void startPreviewNow() {
        if (camera == null || !surfaceReady) return;
        startLiveView(surfaceHolder, true);
    }

    /**
     * 0.6: start live view; if the camera isn't ready yet, try again once
     * after 400 ms before showing an error. Returns true if it started now.
     */
    private boolean startLiveView(final SurfaceHolder holder, final boolean retry) {
        try {
            Camera cam = camera.getNormalCamera();
            try { cam.stopPreview(); } catch (Throwable ignored) { }
            cam.setPreviewDisplay(holder);
            cam.startPreview();
            Logger.log("live view started");
            return true;
        } catch (Throwable t) {
            Logger.error("start live view" + (retry ? " (will retry)" : " (retry)"), t);
            if (retry) {
                ui.postDelayed(new Runnable() {
                    public void run() {
                        if (camera != null && surfaceReady && !standby && startLiveView(holder, false)) {
                            if (message.startsWith("Live view")) message = "";
                            refresh();
                        }
                    }
                }, 400);
            } else {
                message = "Live view failed: " + Logger.brief(t);
                refresh();
            }
            return false;
        }
    }

    // ======================================================================
    // The app's own sleep ("standby")
    // ======================================================================

    private final Runnable idleCheck = new Runnable() {
        public void run() {
            int after = sleepSecs();
            if (after > 0 && !standby && state == IDLE && !learning && !dateDueSoon()
                    && SystemClock.elapsedRealtime() - lastActivity >= after * 1000L) {
                enterStandby();
                return; // timers stay off while asleep
            }
            if (after > 0 && !standby) refreshCountdown();
            if (++idleTicks % 10 == 0 && !standby) { updateBatteryText(); refresh(); }
            ui.postDelayed(this, 1000);
        }
    };

    private void enterStandby() {
        Logger.log("standby: going to sleep after " + sleepSecs() + "s idle");
        standby = true;
        prefs.edit().putBoolean("trapAsleep", true).commit(); // 1.0: armed for record-on-wake
        runOnWorkerAndWait(new Runnable() { public void run() { releaseRecorder(); } }, 3000);
        if (camera != null) {
            try { camera.getNormalCamera().stopPreview(); } catch (Throwable ignored) { }
            try { camera.release(); } catch (Throwable t) { Logger.error("camera release (standby)", t); }
            camera = null;
        }
        sleepCover.setVisibility(View.VISIBLE);
        surfaceView.setVisibility(View.GONE); // drop the preview surface; rebuilt on wake
        setSavingBattery(true);
        setPanel(false);
        applyAutoPowerOff();
        logBattery("went to sleep");
        int[] b = readBattery();
        sleepStartPct = b[0];
        sleepStartMv = b[1];
        sleepStartedAt = SystemClock.elapsedRealtime();
        sleepStartUptime = SystemClock.uptimeMillis();
        stopTimers();
        PowerDiag.beforeSleep();
        Logger.log("standby: camera off, screen dark, all timers stopped");
    }

    private void exitStandby(boolean record) {
        Logger.log("standby: waking up, record=" + record);
        prefs.edit().putBoolean("trapAsleep", false).commit();
        CameraClock.sync();
        sleepReport();
        PowerDiag.afterSleep();
        startTimers();
        standby = false;
        lastActivity = SystemClock.elapsedRealtime();
        setPanel(true);
        setSavingBattery(false);
        sleepCover.setVisibility(View.GONE);
        openCamera();
        setupCameraInfo();
        applyAutoPowerOff();
        if (message.length() == 0 || !message.startsWith("Slept")) {
            message = record ? "Woke up: recording" : "Woke up";
        }
        refresh();
        if (surfaceReady) {
            // Surface still exists: start live view directly.
            startPreviewNow();
            if (record) recordSoon(); else armRecorder();
        } else {
            // Rebuild the surface; surfaceCreated starts live view, then records.
            recordAfterSurface = record;
            surfaceView.setVisibility(View.VISIBLE);
        }
    }

    /** 0.4: record straight away (no 300 ms wait). */
    private void recordSoon() {
        handler.post(new Runnable() {
            public void run() { if (state == IDLE) startClip(); }
        });
    }

    /** 0.4: get the recorder ready in the background so a trigger records at once. */
    private void armRecorder() {
        handler.post(new Runnable() {
            public void run() {
                if (state == IDLE && !recorderReady && camera != null && !standby) {
                    setupRecorder();
                    refresh();
                }
            }
        });
    }

    /** Sony's monitor on/off (used by their own apps); may be unsupported on older bodies. */
    private void setPanel(boolean on) {
        if (displayManager == null) return;
        if (on && !panelOff) return;
        try {
            displayManager.switchDisplayOutputTo(on ? DisplayManager.DEVICE_ID_SETTING_RELEASE
                                                    : DisplayManager.DEVICE_ID_NONE);
            panelOff = !on;
            Logger.log("monitor " + (on ? "restored" : "switched off"));
        } catch (Throwable t) {
            Logger.error("monitor " + (on ? "on" : "off"), t);
        }
    }

    private void setSavingBattery(boolean on) {
        if (displayManager == null) return;
        try {
            displayManager.setSavingBatteryMode(on ? DisplayManager.SAVING_BATTERY_ON : DisplayManager.SAVING_BATTERY_OFF);
            Logger.log("display saving battery " + (on ? "ON" : "OFF"));
        } catch (Throwable t) {
            Logger.error("saving battery mode", t);
        }
    }

    private void installCrashLogger() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        if (previous instanceof CrashLogger) return;
        Thread.setDefaultUncaughtExceptionHandler(new CrashLogger(previous));
    }

    private static class CrashLogger implements Thread.UncaughtExceptionHandler {
        private final Thread.UncaughtExceptionHandler previous;
        CrashLogger(Thread.UncaughtExceptionHandler previous) { this.previous = previous; }
        public void uncaughtException(Thread th, Throwable e) {
            Logger.error("CRASH in thread " + th.getName(), e);
            if (previous != null) previous.uncaughtException(th, e);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent); // 1.2: so onResume sees a date trigger alarm
    }

    @Override
    protected void onPause() {
        running = null;
        ui.removeCallbacks(dateBackup);
        super.onPause();
        Logger.log("onPause");
        prefs.edit().putLong("pauseGap", SystemClock.elapsedRealtime() - SystemClock.uptimeMillis()).commit();
        if (standby) { sleepReport(); PowerDiag.afterSleep(); }
        logBattery("app closing");
        // 1.2: the date trigger alarms are NOT cancelled here, so they still
        // go off while the camera is in Sony's power save. Only exiting with
        // the trash button (or turning the date trigger off) cancels them.
        if (dateReceiverRegistered) {
            try { unregisterReceiver(dateReceiver); } catch (Throwable ignored) { }
            dateReceiverRegistered = false;
        }
        if (battRegistered) {
            try { unregisterReceiver(batteryReceiver); } catch (Throwable ignored) { }
            battRegistered = false;
        }
        ui.removeCallbacksAndMessages(null);
        handler.removeCallbacksAndMessages(null);
        // Stop and release the recorder on its own thread, and wait for it.
        runOnWorkerAndWait(new Runnable() {
            public void run() {
                if (state == RECORDING && recorder != null) {
                    try { recorder.stop(); } catch (Throwable t) { Logger.error("stop on pause", t); }
                    // Let the camera finish writing the clip before the recorder goes.
                    try { Thread.sleep(1500); } catch (InterruptedException ignored) { }
                }
                state = IDLE;
                releaseRecorder();
            }
        }, 5000);
        surfaceHolder.removeCallback(this);
        standby = false;
        recordAfterSurface = false;
        setPanel(true);
        setSavingBattery(false);
        surfaceView.setVisibility(View.VISIBLE);
        if (displayManager != null) {
            try { displayManager.finish(); } catch (Throwable ignored) { }
            displayManager = null;
        }
        if (camera != null) {
            try { camera.getNormalCamera().stopPreview(); } catch (Throwable ignored) { }
            try { camera.release(); } catch (Throwable t) { Logger.error("camera release", t); }
            camera = null;
        }
        try { setAutoPowerOffMode(true); } catch (Throwable ignored) { }
        setColorDepth(false);
        Logger.log("onPause done, recorder released");
        // Recorder and camera are released, so the card is free again.
        Logger.copyToCard("session closed normally");
        TriggerLog.writeToCard();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (worker != null) worker.quit();
    }

    /** Run r on the recorder thread and wait (up to timeoutMs) for it to finish. */
    private void runOnWorkerAndWait(final Runnable r, long timeoutMs) {
        final Object lock = new Object();
        final boolean[] done = { false };
        handler.post(new Runnable() {
            public void run() {
                try { r.run(); } catch (Throwable t) { Logger.error("worker task", t); }
                synchronized (lock) { done[0] = true; lock.notifyAll(); }
            }
        });
        long end = SystemClock.elapsedRealtime() + timeoutMs;
        synchronized (lock) {
            while (!done[0]) {
                long left = end - SystemClock.elapsedRealtime();
                if (left <= 0) { Logger.log("worker task timed out"); break; }
                try { lock.wait(left); } catch (InterruptedException e) { break; }
            }
        }
    }

    private void exitApp() {
        cancelDateAlarm();
        prefs.edit().putBoolean("trapAsleep", false).commit();
        prefs.edit().putBoolean("open", false).commit();
        finish();
    }

    // ======================================================================
    // Preview and recorder
    // ======================================================================

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceReady = true;
        Logger.log("surfaceCreated, camera=" + (camera != null));
        if (camera == null) { refresh(); return; }
        Logger.log("step 2: start live view");
        final boolean liveOk = startLiveView(holder, true);
        if (liveOk) Logger.log("step 2: ok");
        refresh();
        Logger.log("screen text set: " + cornerView.getText());
        // 0.4: record at once if this wake-up was a trigger, otherwise arm
        // the recorder now so the next trigger records without "Preparing".
        // 0.6: if live view is being retried, wait for the retry first.
        Runnable next = new Runnable() {
            public void run() {
                if (recordAfterSurface || recordWhenReady) {
                    recordAfterSurface = false;
                    recordWhenReady = false;
                    recordSoon();
                } else {
                    armRecorder();
                }
            }
        };
        if (liveOk) next.run(); else ui.postDelayed(next, 700);
    }

    private final Runnable uiHeartbeat = new Runnable() {
        public void run() {
            if (standby) return;
            Logger.log("ui alive");
            ui.postDelayed(this, 6000);
        }
    };

    private final Runnable heartbeat = new Runnable() {
        public void run() {
            if (standby) return;
            Logger.log("alive: state=" + state + " recorderReady=" + recorderReady
                    + " menu=" + menuVisible + " msg=" + message);
            handler.postDelayed(this, 3000);
        }
    };

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        Logger.log("key " + (event.getAction() == KeyEvent.ACTION_DOWN ? "down" : "up")
                + " scancode=" + event.getScanCode() + " keycode=" + event.getKeyCode()
                + " repeat=" + event.getRepeatCount());
        try {
            return super.dispatchKeyEvent(event);
        } catch (Throwable t) {
            Logger.error("key handling", t);
            return true;
        }
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) { }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) { surfaceReady = false; }

    private void setupRecorder() {
        releaseRecorder();
        if (camera == null) return;
        String step = "start";
        try {
            Logger.log("step 3: set up video recorder");
            step = "getExternalMediaIds";
            String[] media = AvindexStore.getExternalMediaIds();
            if (media == null || media.length == 0) {
                Logger.log("step 3: no memory card media id");
                message = "No memory card";
                return;
            }
            Logger.log("step 3: media id " + media[0]);
            step = "new MediaRecorder";
            recorder = new MediaRecorder();
            step = "setVideoSource";
            recorder.setVideoSource(1); // camera
            step = "setOutputMedia";
            recorder.setOutputMedia(media[0]);
            step = "setCamera";
            recorder.setCamera(camera);
            step = "setListeners";
            recorder.setOnRecordListener(recordListener);
            recorder.setOnErrorListener(errorListener);
            step = "prepare";
            recorder.prepare();
            recorderReady = true;
            Logger.log("step 3: ok, recorder ready");
        } catch (Throwable t) {
            Logger.error("recorder setup at " + step, t);
            message = "Recorder failed at " + step + ": " + Logger.brief(t);
            recorderReady = false;
        }
    }

    private void releaseRecorder() {
        recorderReady = false;
        if (recorder != null) {
            try { recorder.release(); } catch (Throwable ignored) { }
            recorder = null;
        }
    }

    private final MediaRecorder.OnRecordListener recordListener = new MediaRecorder.OnRecordListener() {
        public void onStarted(final boolean ok, MediaRecorder mr) {
            handler.post(new Runnable() { public void run() { onRecStarted(ok); } });
        }
        public void onStopped(MediaRecorder mr) {
            handler.post(new Runnable() { public void run() { onRecStopped(); } });
        }
    };

    private final MediaRecorder.OnErrorListener errorListener = new MediaRecorder.OnErrorListener() {
        public void onError(final int what, MediaRecorder mr) {
            handler.post(new Runnable() { public void run() {
                Logger.log("recorder error " + what);
                message = "Recording error " + what;
                handler.removeCallbacks(ticker);
                state = IDLE;
                setupRecorder();
                applyAutoPowerOff();
                refresh();
            } });
        }
    };

    // ======================================================================
    // Clip control
    // ======================================================================

    private void onTrigger() {
        switch (state) {
            case IDLE:
                startClip();
                break;
            case RECORDING:
                if (retrigger == RT_STOP) {
                    stopClip();
                } else if (retrigger == RT_EXTEND) {
                    stopAt = SystemClock.elapsedRealtime() + LENGTHS[lengthIndex] * 1000L;
                    message = "Extended";
                    TriggerLog.add("Extended clip (" + (triggerReason != null ? triggerReason : "trigger") + ")");
                    triggerReason = null;
                    refresh();
                }
                break;
            default:
                break; // starting/stopping: ignore
        }
    }

    private void startClip() {
        Logger.log("startClip, ready=" + recorderReady);
        if (!recorderReady) {
            // 0.4: prepare and start in one go (no "Preparing..." pause).
            if (camera != null) setupRecorder();
            if (!recorderReady) { refresh(); return; }
            Logger.log("recorder prepared, starting at once");
        }
        firstStartRetry = true;
        state = STARTING;
        message = "";
        setAutoPowerOffMode(false);
        try {
            recorder.start();
        } catch (Throwable first) {
            Logger.error("start failed, re-preparing", first);
            setupRecorder();
            try {
                recorder.start();
            } catch (Throwable e) {
                Logger.error("start failed", e);
                message = "Could not start: " + Logger.brief(e);
                state = IDLE;
                applyAutoPowerOff();
                refresh();
                return;
            }
        }
        // onStarted normally arrives quickly; don't hang if it never does.
        handler.postDelayed(new Runnable() {
            public void run() { if (state == STARTING) onRecStarted(true); }
        }, 4000);
        refresh();
    }

    private void onRecStarted(boolean ok) {
        Logger.log("onRecStarted ok=" + ok + " state=" + state);
        if (state != STARTING) return;
        if (!ok && firstStartRetry) {
            // 0.4: we no longer wait after preparing; if the camera wasn't
            // quite ready, re-prepare and try once more.
            firstStartRetry = false;
            Logger.log("camera not ready to record, retrying once in 300 ms");
            state = IDLE;
            releaseRecorder();
            handler.postDelayed(new Runnable() {
                public void run() {
                    if (state != IDLE) return;
                    setupRecorder();
                    if (!recorderReady) { refresh(); return; }
                    state = STARTING;
                    try { recorder.start(); }
                    catch (Throwable e) {
                        Logger.error("retry start failed", e);
                        message = "Could not start: " + Logger.brief(e);
                        state = IDLE;
                        applyAutoPowerOff();
                        refresh();
                    }
                }
            }, 300);
            return;
        }
        if (!ok) {
            TriggerLog.add("Failed: camera refused to record (" + (triggerReason != null ? triggerReason : "camera woke up") + ")");
            triggerReason = null;
            message = "Camera refused to record (card full / wrong mode?)";
            state = IDLE;
            applyAutoPowerOff();
            refresh();
            return;
        }
        state = RECORDING;
        TriggerLog.add("Recorded " + fmt(LENGTHS[lengthIndex]) + " clip ("
                + (triggerReason != null ? triggerReason : "camera woke up") + ")");
        triggerReason = null;
        clipStartedAt = SystemClock.elapsedRealtime();
        stopAt = clipStartedAt + LENGTHS[lengthIndex] * 1000L;
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    private void stopClip() {
        Logger.log("stopClip state=" + state);
        if (state != RECORDING && state != STARTING) return;
        state = STOPPING;
        handler.removeCallbacks(ticker);
        try {
            recorder.stop();
        } catch (Throwable e) {
            Logger.error("stop failed", e);
        }
        handler.postDelayed(new Runnable() {
            public void run() { if (state == STOPPING) onRecStopped(); }
        }, 5000);
        refresh();
    }

    private void onRecStopped() {
        Logger.log("onRecStopped state=" + state);
        if (state != IDLE) {
            lastClipEnd = CameraClock.now();
            prefs.edit().putLong("lastClipEnd", lastClipEnd).commit();
            if (DELAYS[delayIndex] > 0) {
                Logger.log("delay between shots: next trigger allowed in " + fmtDelay(DELAYS[delayIndex]));
            }
        }
        lastActivity = SystemClock.elapsedRealtime();
        boolean cameraStoppedItself = (state == RECORDING);
        handler.removeCallbacks(ticker);
        state = IDLE;
        if (cameraStoppedItself) message = "Camera stopped the clip (limit, card or heat)";
        // 0.4: re-arm straight away so the next trigger records at once.
        // (Sleep closes the camera anyway, so an armed recorder no longer
        // stops the camera trap from sleeping.)
        setupRecorder();
        applyAutoPowerOff();
        refresh();
    }

    private final Runnable ticker = new Runnable() {
        public void run() {
            if (state != RECORDING) return;
            if (SystemClock.elapsedRealtime() >= stopAt) {
                stopClip();
                return;
            }
            refresh();
            handler.postDelayed(this, 250);
        }
    };

    // ======================================================================
    // Keys
    // ======================================================================

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        int sc = event.getScanCode();
        if (event.getRepeatCount() > 0) return true;
        lastActivity = SystemClock.elapsedRealtime();

        if (standby) {
            if (sc == ScalarInput.ISV_KEY_DELETE || sc == ScalarInput.ISV_KEY_SK2) {
                exitApp();
                return true;
            }
            // 0.4: a half-press sends 516 then 517 (and a full press 518).
            // All of them count as the trigger while asleep, so a blocked
            // trigger can no longer wake the screen through its companion key.
            if (contains(triggers, sc) || contains(SHUTTER_KEYS, sc)) {
                String why = triggerBlockedReason();
                if (why != null) {
                    if (contains(triggers, sc)) {
                        Logger.log("trigger " + sc + " ignored while asleep: " + why);
                        TriggerLog.add("Ignored (" + keyName(sc) + "): " + why);
                    }
                    return true; // stay fully asleep
                }
            }
            Logger.log("standby: woken by key " + sc);
            if (contains(triggers, sc)) triggerReason = keyName(sc);
            exitStandby(contains(triggers, sc));
            return true;
        }

        if (editing != ED_NONE) {
            handleEditorKey(sc);
            refresh();
            return true;
        }

        if (learning) {
            if (contains(NAV_KEYS, sc) || sc == 0) {
                learning = false;
                message = "Learning cancelled";
            } else {
                addTrigger(sc);
                learning = false;
                message = "Added trigger: " + keyName(sc);
            }
            refresh();
            return true;
        }

        if (contains(triggers, sc)) {
            String why = state == IDLE ? triggerBlockedReason() : null;
            if (why != null) {
                message = "Trigger ignored: " + why;
                Logger.log("trigger " + sc + " ignored: " + why);
                TriggerLog.add("Ignored (" + keyName(sc) + "): " + why);
                refresh();
                return true;
            }
            triggerReason = keyName(sc);
            handler.post(new Runnable() { public void run() { onTrigger(); } });
            return true;
        }

        if (handleDial(sc)) return true;

        switch (sc) {
            case ScalarInput.ISV_KEY_MENU:
            case ScalarInput.ISV_KEY_SK1:
                if (advanced) advanced = false;      // back to main menu
                else menuVisible = !menuVisible;
                break;
            case ScalarInput.ISV_KEY_DELETE:
            case ScalarInput.ISV_KEY_SK2:
                // onPause (which follows finish) stops any running clip.
                exitApp();
                return true;
            case ScalarInput.ISV_KEY_UP:
                if (!menuVisible) break;
                if (advanced) advRow = (advRow + A_ROWS - 1) % A_ROWS;
                else row = (row + ROWS - 1) % ROWS;
                break;
            case ScalarInput.ISV_KEY_DOWN:
                if (!menuVisible) break;
                if (advanced) advRow = (advRow + 1) % A_ROWS;
                else row = (row + 1) % ROWS;
                break;
            case ScalarInput.ISV_KEY_LEFT:
                if (!menuVisible) break;
                if (advanced && (advRow == A_LEARN || advRow == A_RESET || advRow == A_BACK)) advanced = false;
                else changeSetting(-1);
                break;
            case ScalarInput.ISV_KEY_RIGHT:
                if (!menuVisible) break;
                if (!advanced && row == ROW_ADVANCED) { advanced = true; advRow = 0; }
                else changeSetting(+1);
                break;
            case ScalarInput.ISV_KEY_ENTER:
                if (!menuVisible) { menuVisible = true; break; }
                if (!advanced) {
                    if (row == ROW_ADVANCED) { advanced = true; advRow = 0; }
                    else changeSetting(+1);
                } else if (advRow == A_LEARN) {
                    learning = true;
                    message = "Press the remote button now (any menu key cancels)";
                } else if (advRow == A_RESET) {
                    triggers = DEFAULT_TRIGGERS.clone();
                    saveSettings();
                    message = "Trigger buttons reset";
                } else if (advRow == A_BACK) {
                    advanced = false;
                } else if (advRow == A_WIN1 || advRow == A_WIN2 || advRow == A_DATE) {
                    openEditor(advRow == A_WIN1 ? ED_WIN1 : advRow == A_WIN2 ? ED_WIN2 : ED_DATE);
                } else {
                    changeSetting(+1);
                }
                break;
            default:
                // Log unknown keys so remote codes can be found in the log.
                Logger.log("key scancode " + sc);
                return super.onKeyDown(keyCode, event);
        }
        refresh();
        return true;
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        int sc = event.getScanCode();
        if (standby) return true; // key-ups never wake anything
        if (contains(triggers, sc) || contains(NAV_KEYS, sc)) return true;
        return super.onKeyUp(keyCode, event);
    }

    private void changeSetting(int dir) {
        if (advanced) {
            if (advRow == A_WAKE) { recordOnWake = !recordOnWake; saveSettings(); }
            else if (advRow == A_DELAY) {
                delayIndex = clamp(delayIndex + dir, 0, DELAYS.length - 1);
                saveSettings();
            } else if (advRow == A_WIN1 || advRow == A_WIN2) {
                int w = advRow == A_WIN1 ? 0 : 1;
                winOn[w] = !winOn[w];
                saveSettings();
            } else if (advRow == A_DATE) {
                openEditor(ED_DATE);
            }
            return;
        }
        if (state != IDLE && row != ROW_RETRIGGER) {
            message = "Stop the clip to change this";
            return;
        }
        switch (row) {
            case ROW_LENGTH:
                lengthIndex = clamp(lengthIndex + dir, 0, LENGTHS.length - 1);
                break;
            case ROW_RETRIGGER:
                // Extend Trigger: on = extend the clip, off = ignore
                retrigger = (retrigger == RT_EXTEND) ? RT_IGNORE : RT_EXTEND;
                break;
            case ROW_SLEEPTIME:
                sleepTimeIndex = clamp(sleepTimeIndex + dir, 0, SLEEP_TIMES.length - 1);
                lastActivity = SystemClock.elapsedRealtime(); // restart the countdown
                break;
            case ROW_SLEEP:
                // Start Camera Trap: on (sleep after 30 s) / off (stay awake)
                sleepIndex = sleepIndex > 0 ? 0 : 1;
                allowSleep = sleepIndex > 0;
                lastActivity = SystemClock.elapsedRealtime();
                applyAutoPowerOff();
                break;
            default:
                return;
        }
        saveSettings();
        refreshCountdown();
    }

    // ======================================================================
    // Time editors: ◀▶ move between fields, ▲▼ change, ● or MENU save
    // ======================================================================

    private void openEditor(int which) {
        editing = which;
        editField = 0;
        if (which == ED_DATE) {
            edOn = true;
            edCal = CameraClock.calendar();
            if (dateTime > CameraClock.now()) {
                edCal.setTimeInMillis(dateTime);
            } else {
                edCal.add(Calendar.DAY_OF_MONTH, 1);
                edCal.set(Calendar.SECOND, 0);
                edCal.set(Calendar.MILLISECOND, 0);
                edCal.set(Calendar.MINUTE, (edCal.get(Calendar.MINUTE) / 5) * 5);
            }
        } else {
            int w = which == ED_WIN1 ? 0 : 1;
            edOn = true;
            edStart = winStart[w];
            edEnd = winEnd[w];
        }
    }

    private void handleEditorKey(int sc) {
        int fields = editing == ED_DATE ? 6 : 5;
        switch (sc) {
            case ScalarInput.ISV_KEY_LEFT:  editField = (editField + fields - 1) % fields; break;
            case ScalarInput.ISV_KEY_RIGHT: editField = (editField + 1) % fields; break;
            case ScalarInput.ISV_KEY_UP:    editValue(+1); break;
            case ScalarInput.ISV_KEY_DOWN:  editValue(-1); break;
            case ScalarInput.ISV_KEY_ENTER: saveEditor(); break;
            case ScalarInput.ISV_KEY_MENU:
            case ScalarInput.ISV_KEY_SK1:
                // 0.6: leaving the editor keeps your changes (no more "Not saved").
                saveEditor();
                break;
            default: break;
        }
    }

    private void editValue(int d) {
        if (editField == 0) { edOn = !edOn; return; }
        if (editing == ED_DATE) {
            switch (editField) {
                case 1: edCal.add(Calendar.DAY_OF_MONTH, d); break;
                case 2: edCal.add(Calendar.MONTH, d); break;
                case 3: edCal.add(Calendar.YEAR, d); break;
                case 4: edCal.add(Calendar.HOUR_OF_DAY, d); break;
                case 5: edCal.add(Calendar.MINUTE, 5 * d); break;
            }
        } else {
            switch (editField) {
                case 1: edStart = (edStart + 60 * d + 1440) % 1440; break;
                case 2: edStart = (edStart / 60) * 60 + ((edStart % 60) + 15 * d + 60) % 60; break;
                case 3: edEnd = (edEnd + 60 * d + 1440) % 1440; break;
                case 4: edEnd = (edEnd / 60) * 60 + ((edEnd % 60) + 15 * d + 60) % 60; break;
            }
        }
    }

    private void saveEditor() {
        if (editing == ED_DATE) {
            long t = edCal.getTimeInMillis();
            if (edOn && t <= CameraClock.now()) {
                message = "That time has already passed - check the camera clock";
                return;
            }
            dateOn = edOn;
            dateTime = t;
            message = dateOn ? "Date trigger set: " + fmtDate(t) : "Date trigger off";
            saveSettings();
            scheduleDateAlarm();
        } else {
            int w = editing == ED_WIN1 ? 0 : 1;
            winOn[w] = edOn;
            winStart[w] = edStart;
            winEnd[w] = edEnd;
            message = "Time Window " + (w + 1) + (edOn ? ": " + hhmm(edStart) + " - " + hhmm(edEnd) : " off");
            saveSettings();
        }
        editing = ED_NONE;
    }

    private String editorText() {
        StringBuilder m = new StringBuilder();
        if (editing == ED_DATE) {
            m.append("TIME AND DATE TRIGGER\n   ");
            m.append(f(0, edOn ? "ON" : "OFF")).append("  ")
             .append(f(1, String.format("%02d", edCal.get(Calendar.DAY_OF_MONTH)))).append(" ")
             .append(f(2, CameraClock.format("MMM", edCal.getTimeInMillis()))).append(" ")
             .append(f(3, String.valueOf(edCal.get(Calendar.YEAR)))).append("  ")
             .append(f(4, String.format("%02d", edCal.get(Calendar.HOUR_OF_DAY)))).append(":")
             .append(f(5, String.format("%02d", edCal.get(Calendar.MINUTE))));
        } else {
            m.append("TIME WINDOW ").append(editing == ED_WIN1 ? 1 : 2).append("\n   ");
            m.append(f(0, edOn ? "ON" : "OFF")).append("  from ")
             .append(f(1, String.format("%02d", edStart / 60))).append(":")
             .append(f(2, String.format("%02d", edStart % 60))).append("  to ")
             .append(f(3, String.format("%02d", edEnd / 60))).append(":")
             .append(f(4, String.format("%02d", edEnd % 60)));
        }
        m.append("\n   Clock now: ").append(fmtDate(CameraClock.now()));
        m.append("\n◀▶ field  ▲▼ change  ● or MENU save");
        return m.toString();
    }

    private String f(int field, String value) {
        return field == editField ? "[" + value + "]" : value;
    }

    // ======================================================================
    // Display
    // ======================================================================

    private final Runnable refreshNow = new Runnable() {
        public void run() { drawScreen(); }
    };

    /** Safe from any thread: redraws on the main thread. */
    private void refresh() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            drawScreen();
        } else {
            ui.removeCallbacks(refreshNow);
            ui.post(refreshNow);
        }
    }

    /** Top-right countdown to the camera trap's sleep. */
    private void refreshCountdown() {
        if (Looper.myLooper() != Looper.getMainLooper()) { refresh(); return; }
        if (!allowSleep || standby) {
            countdownView.setVisibility(View.GONE);
            return;
        }
        countdownView.setVisibility(View.VISIBLE);
        if (state != IDLE) {
            countdownView.setText("CAMERA TRAP\nrecording");
            return;
        }
        long left = sleepSecs() - (SystemClock.elapsedRealtime() - lastActivity) / 1000;
        if (left < 0) left = 0;
        countdownView.setText("CAMERA TRAP\nsleep in " + fmt(left));
    }

    private String shownMessage = "";
    private long shownMessageAt;

    private void drawScreen() {
        refreshCountdown();
        // 0.6: one-off messages clear themselves after 8 seconds.
        long nowMs = SystemClock.elapsedRealtime();
        if (!message.equals(shownMessage)) { shownMessage = message; shownMessageAt = nowMs; }
        else if (message.length() > 0 && nowMs - shownMessageAt > 8000) { message = ""; shownMessage = ""; }

        StringBuilder info = new StringBuilder();
        appendInfo(info, shutterText);
        appendInfo(info, apertureText);
        appendInfo(info, isoText);
        appendInfo(info, evText);
        appendInfo(info, "CLIP " + fmt(LENGTHS[lengthIndex]));
        appendInfo(info, batteryText);
        appendInfo(info, CameraClock.format("HH:mm", CameraClock.now()));
        infoView.setText(info);

        // 0.7: status on the top line next to the name, READY in green.
        String status;
        int statusColor;
        switch (state) {
            case STARTING: status = "STARTING..."; statusColor = 0xFFFFB000; break;
            case RECORDING: {
                long now = SystemClock.elapsedRealtime();
                long left = Math.max(0, (stopAt - now + 999) / 1000);
                status = "● REC " + fmt((now - clipStartedAt) / 1000) + "  stops in " + fmt(left);
                statusColor = 0xFFFF5050;
                break;
            }
            case STOPPING: status = "SAVING..."; statusColor = Color.WHITE; break;
            default:
                if (camera != null) { status = "READY"; statusColor = 0xFF3CDC50; }
                else { status = "NO CAMERA"; statusColor = 0xFFFFB000; }
                break;
        }
        android.text.SpannableStringBuilder s = new android.text.SpannableStringBuilder("Wildeye  ");
        int st = s.length();
        s.append(status);
        s.setSpan(new android.text.style.ForegroundColorSpan(statusColor), st, s.length(), 0);
        String blocked = state == IDLE ? triggerBlockedReason() : null;
        if (blocked != null) s.append("\n").append(blocked);
        if (message.length() > 0) s.append("\n").append(message);
        cornerView.setText(s);
        cornerView.setTextColor(Color.WHITE);

        if (!menuVisible) {
            menuView.setText("MENU: Wildeye settings");
            return;
        }
        StringBuilder m = new StringBuilder();
        if (!advanced) {
            m.append("WILDEYE\n");
            line(m, row == ROW_LENGTH, "Clip Length", fmt(LENGTHS[lengthIndex]));
            line(m, row == ROW_RETRIGGER, "Extend Trigger",
                    retrigger == RT_EXTEND ? "ON (extend clip)" : "OFF (ignore)");
            line(m, row == ROW_SLEEP, "Start Camera Trap",
                    allowSleep ? "ON (sleep after " + fmt(SLEEP_TIMES[sleepTimeIndex]) + ")" : "OFF (stay awake)");
            line(m, row == ROW_SLEEPTIME, "Sleep After", fmt(SLEEP_TIMES[sleepTimeIndex]));
            line(m, row == ROW_ADVANCED, "Advanced", "▶");
            m.append("▲▼ choose  ◀▶ change  MENU hide  ␡ exit");
        } else if (editing != ED_NONE) {
            m.append(editorText());
        } else {
            m.append("WILDEYE: ADVANCED\n");
            line(m, advRow == A_WIN1, "Time Window 1",
                    winOn[0] ? hhmm(winStart[0]) + " - " + hhmm(winEnd[0]) : "OFF");
            line(m, advRow == A_WIN2, "Time Window 2",
                    winOn[1] ? hhmm(winStart[1]) + " - " + hhmm(winEnd[1]) : "OFF");
            line(m, advRow == A_DELAY, "Delay Between Shots", fmtDelay(DELAYS[delayIndex]));
            line(m, advRow == A_WAKE, "If camera powers down",
                    recordOnWake ? "record on wake-up" : "just wait");
            line(m, advRow == A_LEARN, "Add trigger button", learning ? "WAITING..." : "press ●");
            line(m, advRow == A_RESET, "Reset trigger buttons", "press ●");
            line(m, advRow == A_BACK, "Back", "");
            m.append("   Triggers: ");
            for (int i = 0; i < triggers.length; i++) {
                if (i > 0) m.append(", ");
                m.append(keyName(triggers[i]));
            }
            m.append("\n▲▼ choose  ◀▶ change  ● edit  MENU back  ␡ exit");
            if (INFO[advRow].length() > 0) m.append("\n(i) ").append(INFO[advRow]);
        }
        menuView.setText(m);
    }

    private void line(StringBuilder m, boolean selected, String label, String value) {
        m.append(selected ? "▶ " : "   ").append(label);
        if (value.length() > 0) m.append(": ").append(value);
        m.append("\n");
    }

    private static void appendInfo(StringBuilder b, String part) {
        if (part == null || part.length() == 0) return;
        if (b.length() > 0) b.append("    ");
        b.append(part);
    }

    private static String fmt(long seconds) {
        long m = seconds / 60, s = seconds % 60;
        if (m == 0) return s + "s";
        return m + "m" + (s < 10 ? "0" : "") + s + "s";
    }

    private static String keyName(int sc) {
        switch (sc) {
            case ScalarInput.ISV_KEY_STASTOP: return "MOVIE button";
            case ScalarInput.ISV_KEY_LANC_RECSTOP: return "Remote REC";
            case ScalarInput.ISV_KEY_LANC_STASTOP: return "Remote START/STOP";
            case ScalarInput.ISV_KEY_LANC_PHOTOREC: return "Remote PHOTO";
            case ScalarInput.ISV_KEY_S2: return "Shutter full press";
            case ScalarInput.ISV_KEY_S1_1: return "Shutter half press";
            case ScalarInput.ISV_KEY_IR_SHUTTER: return "IR remote shutter";
            case ScalarInput.ISV_KEY_CUSTOM1: return "C1";
            case ScalarInput.ISV_KEY_CUSTOM2: return "C2";
            case ScalarInput.ISV_KEY_CUSTOM3: return "C3";
            case ScalarInput.ISV_KEY_AEL: return "AEL";
            case ScalarInput.ISV_KEY_FN: return "Fn";
            default: return "key " + sc;
        }
    }

    // ======================================================================
    // Settings
    // ======================================================================

    /**
     * 1.9: true only when the CAMERA brought Wildeye back (woken from Sony's
     * power save or switched back on): Sony then starts the app with the
     * extras param_boot_factor / param_from_arbiter. When you open Wildeye
     * yourself from the Application List those extras are missing.
     */
    /** 1.9: extras with their values, to learn what each kind of start looks like. */
    private static String extrasText(Intent in) {
        try {
            android.os.Bundle b = in.getExtras();
            if (b == null) return "-";
            StringBuilder sb = new StringBuilder("{");
            for (String k : b.keySet()) {
                if (sb.length() > 1) sb.append(", ");
                sb.append(k).append("=").append(String.valueOf(b.get(k)));
            }
            return sb.append("}").toString();
        } catch (Throwable t) { return "?"; }
    }

    private static boolean startedByCameraWake(Intent in) {
        try {
            return in != null && in.getExtras() != null
                    && (in.hasExtra("param_boot_factor") || in.hasExtra("param_from_arbiter"));
        } catch (Throwable t) { return false; }
    }

    private void loadSettings() {
        lengthIndex = clamp(prefs.getInt("length", 6), 0, LENGTHS.length - 1); // 1m
        // Extend Trigger: only extend / ignore now ("stop early" removed)
        // 0.6: Extend Trigger always starts OFF when Wildeye opens.
        // 1.4: only when YOU open Wildeye; a restart after Sony's power save
        // (camera trap armed) keeps your settings.
        // 1.9: and only when the camera itself restarted Wildeye. A stale flag
        // (Wildeye closed by a USB install, the playback button, a battery
        // pull) no longer counts, so a normal open always starts with
        // Extend Trigger and Delay Between Shots OFF.
        boolean resumingTrap = prefs.getBoolean("trapAsleep", false) && startedByCameraWake(getIntent());
        lastClipEnd = prefs.getLong("lastClipEnd", 0);
        retrigger = resumingTrap && prefs.getInt("retrigger", RT_IGNORE) == RT_EXTEND ? RT_EXTEND : RT_IGNORE;
        // Start Camera Trap: on/off (older versions stored a sleep time)
        boolean trap = prefs.contains("trap") ? prefs.getBoolean("trap", false)
                : prefs.getInt("sleepAfter", prefs.getBoolean("allowSleep", false) ? 1 : 0) > 0;
        sleepIndex = trap ? 1 : 0;
        allowSleep = trap;
        sleepTimeIndex = clamp(prefs.getInt("sleepTime", 3), 0, SLEEP_TIMES.length - 1);
        recordOnWake = prefs.getBoolean("recordOnWake", true);
        for (int i = 0; i < 2; i++) {
            winOn[i] = prefs.getBoolean("winOn" + i, false);
            winStart[i] = prefs.getInt("winStart" + i, i == 0 ? 6 * 60 : 17 * 60);
            winEnd[i] = prefs.getInt("winEnd" + i, i == 0 ? 19 * 60 : 21 * 60);
        }
        // 1.8: date trigger removed; a date set in an older version is dropped.
        dateOn = false;
        dateTime = 0;
        // 0.6: Delay Between Shots always starts OFF when Wildeye opens.
        delayIndex = resumingTrap ? clamp(prefs.getInt("delayIndex", 0), 0, DELAYS.length - 1) : 0;
        triggers = parseKeys(prefs.getString("triggers", null));
        if (triggers.length == 0) triggers = DEFAULT_TRIGGERS.clone();
        // 2.0: half-press is a default trigger. Add it once to trigger lists
        // saved by older versions.
        if (!prefs.getBoolean("halfPressDefault", false)) {
            if (!contains(triggers, ScalarInput.ISV_KEY_S1_1)) {
                int[] t = new int[triggers.length + 1];
                System.arraycopy(triggers, 0, t, 0, triggers.length);
                t[triggers.length] = ScalarInput.ISV_KEY_S1_1;
                triggers = t;
            }
            prefs.edit().putBoolean("halfPressDefault", true).commit();
            saveSettings();
        }
        logSettings("loaded");
    }

    private void logSettings(String why) {
        StringBuilder k = new StringBuilder();
        for (int i = 0; i < triggers.length; i++) k.append(i > 0 ? "," : "").append(triggers[i]);
        Logger.log("settings " + why + ": length=" + LENGTHS[lengthIndex] + "s retrigger=" + RETRIGGER[retrigger]
 + " cameraTrap=" + allowSleep + " sleepAfter=" + SLEEP_TIMES[sleepTimeIndex] + "s"
 + " win1=" + (winOn[0] ? hhmm(winStart[0]) + "-" + hhmm(winEnd[0]) : "off")
 + " win2=" + (winOn[1] ? hhmm(winStart[1]) + "-" + hhmm(winEnd[1]) : "off")
 + " dateTrigger=" + (dateOn ? fmtDate(dateTime) : "off")
 + " delay=" + fmtDelay(DELAYS[delayIndex])
 + " recordOnWake=" + recordOnWake + " triggers=" + k);
    }

    private void saveSettings() {
        StringBuilder k = new StringBuilder();
        for (int i = 0; i < triggers.length; i++) {
            if (i > 0) k.append(',');
            k.append(triggers[i]);
        }
        prefs.edit()
             .putInt("length", lengthIndex)
             .putInt("retrigger", retrigger)
             .putBoolean("allowSleep", allowSleep)
             .putBoolean("trap", allowSleep)
             .putInt("sleepTime", sleepTimeIndex)
             .putBoolean("recordOnWake", recordOnWake)
             .putBoolean("winOn0", winOn[0]).putInt("winStart0", winStart[0]).putInt("winEnd0", winEnd[0])
             .putBoolean("winOn1", winOn[1]).putInt("winStart1", winStart[1]).putInt("winEnd1", winEnd[1])
             .putBoolean("dateOn", dateOn).putLong("dateTime", dateTime)
             .putInt("delayIndex", delayIndex)
             .putString("triggers", k.toString())
             .commit();
        logSettings("changed");
    }

    private void addTrigger(int sc) {
        if (contains(triggers, sc)) return;
        int[] t = new int[triggers.length + 1];
        System.arraycopy(triggers, 0, t, 0, triggers.length);
        t[triggers.length] = sc;
        triggers = t;
        saveSettings();
    }

    private static int[] parseKeys(String s) {
        if (s == null || s.length() == 0) return new int[0];
        String[] parts = s.split(",");
        int[] out = new int[parts.length];
        int n = 0;
        for (int i = 0; i < parts.length; i++) {
            try { out[n++] = Integer.parseInt(parts[i].trim()); } catch (NumberFormatException ignored) { }
        }
        int[] r = new int[n];
        System.arraycopy(out, 0, r, 0, n);
        return r;
    }

    // ======================================================================
    // Camera system hooks (as used by BetterManual / PMCADemo)
    // ======================================================================

    /** Seconds of idle before the camera trap sleeps; 0 = camera trap off. */
    private int sleepSecs() {
        return allowSleep ? SLEEP_TIMES[sleepTimeIndex] : 0;
    }

    private void applyAutoPowerOff() {
        // 0.7: with Camera Trap ON, Sony's own power save is allowed whenever
        // Wildeye is idle (awake or asleep), so a Sony power-save time shorter
        // than Wildeye's 30 s can take over. Never while recording.
        // 1.0: Sony's power save is only allowed once Wildeye's own countdown
        // has finished (camera trap asleep). Until then Wildeye holds the
        // camera awake, so Sony's Power Save Start Time can be anything and
        // Sony's sleep always comes after Wildeye's.
        // 1.1: but NOT while a date trigger is waiting: in Sony's power save
        // Wildeye isn't running, so the alarm can't fire (seen 6 Dec: set for
        // 15:40, Sony sleep from 15:33, nothing happened). Wildeye's own
        // sleep keeps the alarm alive.
        // 1.2: Sony's power save is allowed while a date trigger waits (its
        // alarms now wake the camera), except in the last minutes before it.
        // 1.5: the overnight test (7 Dec) showed Android alarms can NOT wake
        // the camera from Sony's power save (date trigger at 06:30 missed, the
        // camera slept on until 08:31). So while a date trigger is waiting,
        // Sony's power save stays off and the camera uses Wildeye's own sleep,
        // where the alarms do work (18:04:50 test on 6 Dec).
        setAutoPowerOffMode(standby && state == IDLE && !dateOn);
    }

    private void setAutoPowerOffMode(boolean enable) {
        Logger.log("auto power off -> " + (enable ? "APO/NORMAL (sleep allowed)" : "APO/NO (stay awake)"));
        Intent intent = new Intent("com.android.server.DAConnectionManagerService.apo");
        intent.putExtra("apo_info", enable ? "APO/NORMAL" : "APO/NO");
        sendBroadcast(intent);
    }

    private void notifyAppInfo() {
        Intent intent = new Intent("com.android.server.DAConnectionManagerService.AppInfoReceive");
        intent.putExtra("package_name", getComponentName().getPackageName());
        intent.putExtra("class_name", getComponentName().getClassName());
        // Leave the app when a USB cable is plugged in.
        intent.putExtra("pullingback_key", new String[] { "KEY_USB_CONNECT" });
        // Come back into this app after auto power-off / power cycle.
        intent.putExtra("resume_key", new String[] {
                "KEY_POWER_SLIDE_PON", "KEY_RELEASE_APO", "KEY_PLAY_APO", "KEY_MOVREC_APO",
                "KEY_MEDIA_INOUT_APO", "KEY_LENS_APO", "KEY_ACCESSORY_APO",
                "KEY_DEDICATED_APO", "KEY_POWER_APO", "KEY_PLAY_PON" });
        sendBroadcast(intent);
    }

    private void setColorDepth(boolean high) {
        try {
            Gpelibrary.changeFrameBufferPixel(high
                    ? Gpelibrary.GS_FRAMEBUFFER_TYPE.ABGR8888
                    : Gpelibrary.GS_FRAMEBUFFER_TYPE.RGBA4444);
        } catch (Throwable ignored) { }
    }

    // ======================================================================

    private static boolean contains(int[] a, int v) {
        for (int i = 0; i < a.length; i++) if (a[i] == v) return true;
        return false;
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
