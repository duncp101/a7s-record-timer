package com.github.recordtimer;

import android.os.Build;

/**
 * 1.7: which camera Wildeye is running on. One build serves both the
 * original a7S (ILCE-7S, Android 2.3.7) and the a7S II (ILCE-7SM2, Android
 * 4.4). Both use the same Sony camera, recording, button and clock APIs, so
 * the differences are small; anything model-specific is looked up here.
 */
final class CameraModel {
    static final String MODEL = Build.MODEL == null ? "?" : Build.MODEL.trim();

    static boolean isA7S() { return "ILCE-7S".equalsIgnoreCase(MODEL); }

    static boolean isA7SII() { return "ILCE-7SM2".equalsIgnoreCase(MODEL); }

    /** True for the cameras Wildeye has been written for. */
    static boolean isSupported() { return isA7S() || isA7SII(); }

    /** Short name for the screen. */
    static String name() {
        if (isA7S()) return "a7S";
        if (isA7SII()) return "a7S II";
        return MODEL;
    }

    /** Full line for the log. */
    static String describe() {
        return name() + " (" + MODEL + "), Android " + Build.VERSION.RELEASE + " / API " + Build.VERSION.SDK_INT
                + (isSupported() ? "" : " - NOT A TESTED CAMERA");
    }

    /** a7S II records 4K internally: XAVC S 4K is chosen in the camera's own movie menu. */
    static boolean hasInternal4K() { return isA7SII(); }

    private CameraModel() { }
}
