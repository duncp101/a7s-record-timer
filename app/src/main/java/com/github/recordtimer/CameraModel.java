package com.github.recordtimer;

import android.os.Build;

import com.sony.scalar.sysutil.ScalarProperties;

/**
 * 1.7: which camera Wildeye is running on. One build serves both the
 * original a7S (ILCE-7S, Android 2.3.7) and the a7S II (ILCE-7SM2, Android
 * 4.4). Both use the same Sony camera, recording, button and clock APIs, so
 * the differences are small; anything model-specific is looked up here.
 *
 * 1.9: Build.MODEL is Sony's platform name ("ScalarA"), not the camera, so
 * the model comes from Sony's ScalarProperties ("model.name", e.g. ILCE-7S).
 * The model is only logged, never shown on screen.
 */
final class CameraModel {
    static final String MODEL = readModel();

    private static String readModel() {
        try {
            String m = ScalarProperties.getString(ScalarProperties.PROP_MODEL_NAME);
            if (m != null && m.trim().length() > 0) return m.trim();
        } catch (Throwable ignored) { }
        return Build.MODEL == null ? "?" : Build.MODEL.trim();
    }

    private static String prop(String key) {
        try { String v = ScalarProperties.getString(key); return v == null ? "?" : v; }
        catch (Throwable t) { return "?"; }
    }

    static boolean isA7S() { return "ILCE-7S".equalsIgnoreCase(MODEL); }

    static boolean isA7SII() { return "ILCE-7SM2".equalsIgnoreCase(MODEL); }

    /** True for the cameras Wildeye has been written for. */
    static boolean isSupported() { return isA7S() || isA7SII(); }

    static String name() {
        if (isA7S()) return "a7S";
        if (isA7SII()) return "a7S II";
        return MODEL;
    }

    /** Full line for the log. */
    static String describe() {
        String fw = "?";
        try { fw = ScalarProperties.getFirmwareVersion(); } catch (Throwable ignored) { }
        return name() + " (" + MODEL + ", firmware " + fw + ", platform " + prop(ScalarProperties.PROP_VERSION_PLATFORM)
                + "), Android " + Build.VERSION.RELEASE + " / API " + Build.VERSION.SDK_INT
                + (isSupported() ? "" : " - not a camera Wildeye has been tested on");
    }

    /** a7S II records 4K internally: XAVC S 4K is chosen in the camera's own movie menu. */
    static boolean hasInternal4K() { return isA7SII(); }

    private CameraModel() { }
}
