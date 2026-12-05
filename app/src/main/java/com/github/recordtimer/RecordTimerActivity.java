package com.github.recordtimer;

import android.app.Activity;
import android.content.Context;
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
import android.widget.TextView;

import com.sony.scalar.hardware.CameraEx;
import com.sony.scalar.hardware.avio.DisplayManager;
import com.sony.scalar.media.MediaRecorder;
import com.sony.scalar.provider.AvindexStore;
import com.sony.scalar.sysutil.ScalarInput;
import com.sony.scalar.sysutil.didep.Gpelibrary;

/**
 * Record Timer: a PlayMemories-style camera app for the Sony A7S (ILCE-7S).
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
    private static final int[] SLEEP_AFTER = { 0, 30, 60, 120, 300, 600 }; // seconds, 0 = never
    private static final String[] RETRIGGER = { "Stop early", "Extend clip", "Ignore" };
    private static final int RT_STOP = 0, RT_EXTEND = 1, RT_IGNORE = 2;

    private static final int[] DEFAULT_TRIGGERS = {
            ScalarInput.ISV_KEY_STASTOP,      // camera MOVIE button
            ScalarInput.ISV_KEY_LANC_RECSTOP, // wired remote REC/STOP
            ScalarInput.ISV_KEY_LANC_STASTOP, // wired remote START/STOP
            ScalarInput.ISV_KEY_S2 };         // full press (camera or cable release)

    private static final int ROW_LENGTH = 0, ROW_RETRIGGER = 1, ROW_SLEEP = 2,
            ROW_WAKE = 3, ROW_LEARN = 4, ROW_RESET = 5, ROWS = 6;

    // Keys the menu uses, so they can never be learned as triggers.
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
    private boolean menuVisible = true;
    private boolean learning;
    private boolean recordWhenReady;
    private int row;
    private volatile String message = "";

    private TextView statusView, menuView;

    // ======================================================================
    // Lifecycle
    // ======================================================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        installCrashLogger();
        Logger.init(this);
        worker = new HandlerThread("recorder");
        worker.start();
        handler = new Handler(worker.getLooper());
        // Rescue the log of a previous session (e.g. ended by pulling the battery).
        Logger.copyToCard("previous session");
        Logger.log("==== Record Timer 1.0 start, " + android.os.Build.MODEL);
        prefs = getSharedPreferences("settings", Context.MODE_PRIVATE);
        loadSettings();

        FrameLayout root = new FrameLayout(this);
        SurfaceView surface = new SurfaceView(this);
        surfaceView = surface;
        root.addView(surface, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.FILL_PARENT));

        statusView = makeText(22, Gravity.TOP | Gravity.LEFT);
        root.addView(statusView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP));

        menuView = makeText(17, Gravity.BOTTOM | Gravity.LEFT);
        root.addView(menuView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));

        sleepCover = new TextView(this);
        sleepCover.setBackgroundColor(Color.BLACK);
        sleepCover.setTextColor(Color.BLACK);
        sleepCover.setTextSize(14);
        sleepCover.setGravity(Gravity.CENTER);
        sleepCover.setText("Record Timer is sleeping\nremote / MOVIE = record, other buttons = wake");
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
        setColorDepth(false); // RGBA4444, as Sony's apps use while shooting
        try { notifyAppInfo(); } catch (Throwable t) { Logger.error("notifyAppInfo", t); }

        // If we were open when the camera went to sleep, this resume is the
        // camera waking up again (the user exits with the trash button,
        // which clears the flag).
        boolean wokeUp = prefs.getBoolean("open", false);
        prefs.edit().putBoolean("open", true).commit();
        recordWhenReady = wokeUp && allowSleep && recordOnWake;
        if (wokeUp) message = recordWhenReady ? "Woke up: starting clip" : "Woke up: ready";

        standby = false;
        sleepCover.setVisibility(View.GONE);
        try { displayManager = new DisplayManager(); } catch (Throwable t) { Logger.error("display manager", t); }
        setSavingBattery(false);
        lastActivity = SystemClock.elapsedRealtime();
        openCamera();
        try {
            Logger.log("mode dial status=" + ScalarInput.getKeyStatus(ScalarInput.ISV_KEY_MODE_DIAL).status);
        } catch (Throwable t) { Logger.error("mode dial", t); }
        surfaceHolder.addCallback(this);
        try { applyAutoPowerOff(); } catch (Throwable t) { Logger.error("auto power off", t); }
        refresh();
        logBattery("app opened");
        startTimers();
    }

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
        long ms = SystemClock.elapsedRealtime() - sleepStartedAt;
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

    private void startPreviewNow() {
        if (camera == null || !surfaceReady) return;
        try {
            Camera cam = camera.getNormalCamera();
            cam.setPreviewDisplay(surfaceHolder);
            cam.startPreview();
            Logger.log("live view started");
        } catch (Throwable t) {
            Logger.error("start live view", t);
            message = "Live view failed: " + Logger.brief(t);
        }
    }

    // ======================================================================
    // The app's own sleep ("standby")
    // ======================================================================

    private final Runnable idleCheck = new Runnable() {
        public void run() {
            int after = SLEEP_AFTER[sleepIndex];
            if (after > 0 && !standby && state == IDLE && !learning
                    && SystemClock.elapsedRealtime() - lastActivity >= after * 1000L) {
                enterStandby();
                return; // timers stay off while asleep
            }
            ui.postDelayed(this, 1000);
        }
    };

    private void enterStandby() {
        Logger.log("standby: going to sleep after " + SLEEP_AFTER[sleepIndex] + "s idle");
        standby = true;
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
        stopTimers();
        Logger.log("standby: camera off, screen dark, all timers stopped");
    }

    private void exitStandby(boolean record) {
        Logger.log("standby: waking up, record=" + record);
        sleepReport();
        startTimers();
        standby = false;
        lastActivity = SystemClock.elapsedRealtime();
        setPanel(true);
        setSavingBattery(false);
        sleepCover.setVisibility(View.GONE);
        openCamera();
        applyAutoPowerOff();
        if (message.length() == 0 || !message.startsWith("Slept")) {
            message = record ? "Woke up: recording" : "Woke up";
        }
        refresh();
        if (surfaceReady) {
            // Surface still exists: start live view directly.
            startPreviewNow();
            if (record) recordSoon();
        } else {
            // Rebuild the surface; surfaceCreated starts live view, then records.
            recordAfterSurface = record;
            surfaceView.setVisibility(View.VISIBLE);
        }
    }

    private void recordSoon() {
        handler.postDelayed(new Runnable() {
            public void run() { if (state == IDLE) startClip(); }
        }, 300);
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
    protected void onPause() {
        super.onPause();
        Logger.log("onPause");
        if (standby) sleepReport();
        logBattery("app closing");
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
        try {
            Logger.log("step 2: start live view");
            Camera cam = camera.getNormalCamera();
            cam.setPreviewDisplay(holder);
            cam.startPreview();
            Logger.log("step 2: ok");
        } catch (Throwable t) {
            Logger.error("start live view", t);
            message = "Live view failed: " + Logger.brief(t);
        }
        refresh();
        Logger.log("screen text set: " + statusView.getText());
        if (recordAfterSurface) {
            recordAfterSurface = false;
            recordSoon();
        }
        // v0.3: the recorder is NOT set up here any more. It is set up when
        // a clip is triggered, to test whether preparing it blanks the screen.
        if (recordWhenReady) {
            recordWhenReady = false;
            handler.postDelayed(new Runnable() {
                public void run() { if (state == IDLE) startClip(); }
            }, 800);
        }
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
            if (recordWhenReady) {
                recordWhenReady = false;
                // Give the sensor a moment to settle after wake-up.
                handler.postDelayed(new Runnable() {
                    public void run() { if (state == IDLE) startClip(); }
                }, 800);
            }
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
            if (camera != null) setupRecorder();
            if (!recorderReady) { refresh(); return; }
            // First use: give the freshly prepared recorder a moment, then start.
            state = STARTING;
            message = "Preparing...";
            refresh();
            Logger.log("recorder prepared, screen refreshed");
            handler.postDelayed(new Runnable() {
                public void run() { state = IDLE; startClip(); }
            }, 600);
            return;
        }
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
        if (!ok) {
            message = "Camera refused to record (card full / wrong mode?)";
            state = IDLE;
            applyAutoPowerOff();
            refresh();
            return;
        }
        state = RECORDING;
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
        lastActivity = SystemClock.elapsedRealtime();
        boolean cameraStoppedItself = (state == RECORDING);
        handler.removeCallbacks(ticker);
        state = IDLE;
        if (cameraStoppedItself) message = "Camera stopped the clip (limit, card or heat)";
        if (allowSleep) {
            // An armed recorder keeps the camera busy; let it go so it can sleep.
            Logger.log("releasing recorder so the camera can sleep");
            releaseRecorder();
        }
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
            Logger.log("standby: woken by key " + sc);
            exitStandby(contains(triggers, sc));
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
            handler.post(new Runnable() { public void run() { onTrigger(); } });
            return true;
        }

        switch (sc) {
            case ScalarInput.ISV_KEY_MENU:
            case ScalarInput.ISV_KEY_SK1:
                menuVisible = !menuVisible;
                break;
            case ScalarInput.ISV_KEY_DELETE:
            case ScalarInput.ISV_KEY_SK2:
                // onPause (which follows finish) stops any running clip.
                exitApp();
                return true;
            case ScalarInput.ISV_KEY_UP:
                if (menuVisible) row = (row + ROWS - 1) % ROWS;
                break;
            case ScalarInput.ISV_KEY_DOWN:
                if (menuVisible) row = (row + 1) % ROWS;
                break;
            case ScalarInput.ISV_KEY_LEFT:
                if (menuVisible) changeSetting(-1);
                break;
            case ScalarInput.ISV_KEY_RIGHT:
                if (menuVisible) changeSetting(+1);
                break;
            case ScalarInput.ISV_KEY_ENTER:
                if (!menuVisible) { menuVisible = true; break; }
                if (row == ROW_LEARN) {
                    learning = true;
                    message = "Press the remote button now (any menu key cancels)";
                } else if (row == ROW_RESET) {
                    triggers = DEFAULT_TRIGGERS.clone();
                    saveSettings();
                    message = "Trigger buttons reset";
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
        if (contains(triggers, sc) || contains(NAV_KEYS, sc)) return true;
        return super.onKeyUp(keyCode, event);
    }

    private void changeSetting(int dir) {
        if (state != IDLE && row != ROW_RETRIGGER) {
            message = "Stop the clip to change this";
            return;
        }
        switch (row) {
            case ROW_LENGTH:
                lengthIndex = clamp(lengthIndex + dir, 0, LENGTHS.length - 1);
                break;
            case ROW_RETRIGGER:
                retrigger = (retrigger + RETRIGGER.length + dir) % RETRIGGER.length;
                break;
            case ROW_SLEEP:
                sleepIndex = clamp(sleepIndex + dir, 0, SLEEP_AFTER.length - 1);
                allowSleep = sleepIndex > 0;
                lastActivity = SystemClock.elapsedRealtime();
                if (allowSleep) {
                    handler.post(new Runnable() { public void run() {
                        if (state == IDLE && recorderReady) {
                            Logger.log("sleep allowed: releasing idle recorder");
                            releaseRecorder();
                            refresh();
                        }
                    } });
                }
                applyAutoPowerOff();
                break;
            case ROW_WAKE:
                recordOnWake = !recordOnWake;
                break;
            default:
                return;
        }
        saveSettings();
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

    private void drawScreen() {
        StringBuilder s = new StringBuilder();
        switch (state) {
            case IDLE:
                s.append(camera != null ? "READY  " : "NO CAMERA  ")
                 .append("clip ").append(fmt(LENGTHS[lengthIndex]))
                 .append(allowSleep ? "   sleep after " + fmt(SLEEP_AFTER[sleepIndex]) : "   sleep: OFF");
                break;
            case STARTING:
                s.append("STARTING...");
                break;
            case RECORDING: {
                long now = SystemClock.elapsedRealtime();
                long left = Math.max(0, (stopAt - now + 999) / 1000);
                s.append("● REC ").append(fmt((now - clipStartedAt) / 1000))
                 .append("   stops in ").append(fmt(left));
                break;
            }
            case STOPPING:
                s.append("SAVING...");
                break;
        }
        if (message.length() > 0) s.append("\n").append(message);
        statusView.setText(s);
        statusView.setTextColor(state == RECORDING ? 0xFFFF5050 : Color.WHITE);

        if (!menuVisible) {
            menuView.setText("MENU: settings");
            return;
        }
        StringBuilder m = new StringBuilder();
        line(m, ROW_LENGTH, "Clip length", fmt(LENGTHS[lengthIndex]));
        line(m, ROW_RETRIGGER, "Trigger while recording", RETRIGGER[retrigger]);
        line(m, ROW_SLEEP, "Sleep when idle", allowSleep ? "after " + fmt(SLEEP_AFTER[sleepIndex]) : "Off (stay awake)");
        line(m, ROW_WAKE, "If camera powers down", allowSleep ? (recordOnWake ? "record on wake-up" : "just wait") : "(only with sleep)");
        line(m, ROW_LEARN, "Add trigger button", learning ? "WAITING..." : "press ●");
        line(m, ROW_RESET, "Reset trigger buttons", "press ●");
        m.append("Triggers: ");
        for (int i = 0; i < triggers.length; i++) {
            if (i > 0) m.append(", ");
            m.append(keyName(triggers[i]));
        }
        m.append("\n▲▼ choose  ◀▶ change  MENU hide  ␡ exit");
        menuView.setText(m);
    }

    private void line(StringBuilder m, int r, String label, String value) {
        m.append(r == row ? "▶ " : "   ").append(label).append(": ").append(value).append("\n");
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

    private void loadSettings() {
        lengthIndex = clamp(prefs.getInt("length", 6), 0, LENGTHS.length - 1); // 1m
        retrigger = clamp(prefs.getInt("retrigger", RT_STOP), 0, RETRIGGER.length - 1);
        sleepIndex = clamp(prefs.getInt("sleepAfter", prefs.getBoolean("allowSleep", false) ? 2 : 0),
                0, SLEEP_AFTER.length - 1);
        allowSleep = sleepIndex > 0;
        recordOnWake = prefs.getBoolean("recordOnWake", true);
        triggers = parseKeys(prefs.getString("triggers", null));
        if (triggers.length == 0) triggers = DEFAULT_TRIGGERS.clone();
        logSettings("loaded");
    }

    private void logSettings(String why) {
        StringBuilder k = new StringBuilder();
        for (int i = 0; i < triggers.length; i++) k.append(i > 0 ? "," : "").append(triggers[i]);
        Logger.log("settings " + why + ": length=" + LENGTHS[lengthIndex] + "s retrigger=" + RETRIGGER[retrigger]
 + " sleepAfter=" + SLEEP_AFTER[sleepIndex] + "s recordOnWake=" + recordOnWake + " triggers=" + k);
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
             .putInt("sleepAfter", sleepIndex)
             .putBoolean("recordOnWake", recordOnWake)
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

    private void applyAutoPowerOff() {
        setAutoPowerOffMode(standby && state == IDLE);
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
