package com.yuanbao.imguitpl;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Shared recording preferences for the screen-recording engine. */
final class RecSettings {
    private static final String PREFS = "rec_settings";
    static final String K_RES = "resolution";
    static final String K_BITRATE = "bitrate_mbps";
    static final String K_FPS = "fps";
    static final String K_MIC = "mic";
    static final String K_AUDIO = "audio_source";
    static final String K_DURATION = "duration_min";
    static final String K_LOCK = "stop_on_lock";

    static final String RES_NATIVE = "native";
    static final String RES_1080 = "1080p";
    static final String RES_720 = "720p";
    static final String RES_480 = "480p";
    static final String[] RES_VALUES = {RES_NATIVE, RES_1080, RES_720, RES_480};
    static final String[] RES_LABELS = {"原始分辨率", "1080P", "720P", "480P"};
    static final int[] BITRATES = {1, 4, 6, 8, 16, 24, 32, 50};
    static final int[] FPS_VALUES = {15, 24, 30, 48, 60, 90, 120, 144};
    static final int[] DURATIONS = {0, 1, 3, 5, 10, 30, 60};
    static final String[] DURATION_LABELS = {"不限", "1 分钟", "3 分钟", "5 分钟", "10 分钟", "30 分钟", "60 分钟"};
    static final String AUDIO_OFF = "off";
    static final String AUDIO_MIC = "mic";
    static final String AUDIO_INTERNAL = "internal";

    private RecSettings() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String resolution(Context c) {
        return prefs(c).getString(K_RES, RES_NATIVE);
    }

    static void setResolution(Context c, String v) {
        prefs(c).edit().putString(K_RES, v).apply();
    }

    static int bitrateMbps(Context c) {
        return prefs(c).getInt(K_BITRATE, 8);
    }

    static void setBitrateMbps(Context c, int v) {
        prefs(c).edit().putInt(K_BITRATE, v).apply();
    }

    static int fps(Context c) {
        return prefs(c).getInt(K_FPS, 30);
    }

    static void setFps(Context c, int v) {
        prefs(c).edit().putInt(K_FPS, v).apply();
    }

    static boolean internalSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
    }

    /** off / mic / internal. Old installations only stored the K_MIC boolean. */
    static String audioMode(Context c) {
        SharedPreferences sp = prefs(c);
        String mode = sp.getString(K_AUDIO, null);
        if (mode == null) mode = sp.getBoolean(K_MIC, false) ? AUDIO_MIC : AUDIO_OFF;
        if (AUDIO_INTERNAL.equals(mode) && !internalSupported()) mode = AUDIO_OFF;
        if (!AUDIO_MIC.equals(mode) && !AUDIO_INTERNAL.equals(mode)) mode = AUDIO_OFF;
        return mode;
    }

    static void setAudioMode(Context c, String mode) {
        if (AUDIO_INTERNAL.equals(mode) && !internalSupported()) mode = AUDIO_OFF;
        if (!AUDIO_MIC.equals(mode) && !AUDIO_INTERNAL.equals(mode)) mode = AUDIO_OFF;
        prefs(c).edit().putString(K_AUDIO, mode)
                .putBoolean(K_MIC, AUDIO_MIC.equals(mode)).apply();
    }

    static int audioModeInt(Context c) {
        String mode = audioMode(c);
        if (AUDIO_MIC.equals(mode)) return 1;
        if (AUDIO_INTERNAL.equals(mode)) return 2;
        return 0;
    }

    static boolean mic(Context c) {
        return AUDIO_MIC.equals(audioMode(c));
    }

    static void setMic(Context c, boolean v) {
        setAudioMode(c, v ? AUDIO_MIC : AUDIO_OFF);
    }

    static int durationMin(Context c) {
        return prefs(c).getInt(K_DURATION, 0);
    }

    static void setDurationMin(Context c, int v) {
        prefs(c).edit().putInt(K_DURATION, v).apply();
    }

    static boolean stopOnLock(Context c) {
        return prefs(c).getBoolean(K_LOCK, false);
    }

    static void setStopOnLock(Context c, boolean v) {
        prefs(c).edit().putBoolean(K_LOCK, v).apply();
    }

    static boolean hasMicPermission(Context c) {
        return Build.VERSION.SDK_INT < 23 ||
                c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    /** Shared with the root native overlay (used only to authorize its Activity launch). */
    static String recordToken(Context c) {
        File f = new File(c.getFilesDir(), "record_token");
        try {
            if (f.exists() && f.length() > 16) {
                FileInputStream in = new FileInputStream(f);
                byte[] b = new byte[96];
                int n = in.read(b);
                in.close();
                if (n > 0) {
                    String s = new String(b, 0, n, StandardCharsets.UTF_8).trim();
                    if (s.matches("[0-9a-fA-F]{16,64}")) return s;
                }
            }
        } catch (Throwable ignored) {}
        String token = UUID.randomUUID().toString().replace("-", "");
        File tmp = new File(c.getFilesDir(), "record_token.tmp");
        try {
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(token.getBytes(StandardCharsets.UTF_8));
            out.close();
            if (!tmp.renameTo(f)) {
                f.delete();
                if (!tmp.renameTo(f)) tmp.delete();
            }
        } catch (Throwable t) {
            tmp.delete();
        }
        return token;
    }

    static boolean validRecordToken(Context c, String token) {
        if (token == null) return false;
        return token.trim().equals(recordToken(c));
    }

    /** Computes video width/height for the selected quality, preserving screen aspect. */
    static int[] videoSize(Context c, int sw, int sh) {
        if (sw <= 0) sw = 1080;
        if (sh <= 0) sh = 1920;
        sw &= ~1;
        sh &= ~1;
        if (sw < 2) sw = 2;
        if (sh < 2) sh = 2;
        String res = resolution(c);
        int targetShort;
        if (RES_1080.equals(res)) targetShort = 1080;
        else if (RES_720.equals(res)) targetShort = 720;
        else if (RES_480.equals(res)) targetShort = 480;
        else return new int[]{sw, sh};
        int shortSide = Math.min(sw, sh);
        if (targetShort >= shortSide) return new int[]{sw, sh};
        double scale = targetShort / (double) shortSide;
        int w = Math.max(2, (int) Math.round(sw * scale)) & ~1;
        int h = Math.max(2, (int) Math.round(sh * scale)) & ~1;
        return new int[]{Math.max(2, w), Math.max(2, h)};
    }

    /** Writes the configuration consumed by the root native low-level recorder. */
    static void writeRootConfig(Context c) {
        try {
            recordToken(c);
            WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
            DisplayMetrics dm = new DisplayMetrics();
            if (wm != null && wm.getDefaultDisplay() != null) {
                wm.getDefaultDisplay().getRealMetrics(dm);
            } else {
                dm = c.getResources().getDisplayMetrics();
            }
            int[] sz = videoSize(c, dm.widthPixels, dm.heightPixels);
            String text = "bitrate_bps=" + (bitrateMbps(c) * 1000000) + "\n"
                    + "width=" + sz[0] + "\n"
                    + "height=" + sz[1] + "\n"
                    + "fps=" + fps(c) + "\n"
                    + "duration_sec=" + (durationMin(c) * 60) + "\n"
                    + "audio=" + audioModeInt(c) + "\n";
            File dir = c.getFilesDir();
            File tmp = new File(dir, "root_rec_cfg.tmp");
            File dst = new File(dir, "root_rec_cfg");
            FileOutputStream out = null;
            try {
                out = new FileOutputStream(tmp);
                out.write(text.getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
                out.close();
                out = null;
                if (!tmp.renameTo(dst)) {
                    dst.delete();
                    if (!tmp.renameTo(dst)) return;
                }
            } finally {
                if (out != null) {
                    try { out.close(); } catch (Throwable ignored) {}
                }
                if (tmp.exists()) tmp.delete();
            }
        } catch (Throwable ignored) {}
    }
}
