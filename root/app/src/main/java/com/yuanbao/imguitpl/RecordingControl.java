package com.yuanbao.imguitpl;

import android.content.Context;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Controls the root screen-recording helper through small command/state files. */
final class RecordingControl {
    static final int START_OK = 1;
    static final int START_ALREADY = 2;
    static final int START_FAILED = 0;

    private static final String STATE_FILE = "rec_state";
    private static final String CMD_FILE = "rec_cmd";

    private RecordingControl() {}

    static void ensureStateFile(Context c) {
        File state = new File(c.getFilesDir(), STATE_FILE);
        if (!state.exists() || !state.canWrite()) {
            if (state.exists()) state.delete();
            FileOutputStream out = null;
            try {
                out = new FileOutputStream(state);
                out.write("0\n".getBytes(StandardCharsets.UTF_8));
                out.close();
                out = null;
            } catch (Throwable ignored) {
            } finally {
                if (out != null) {
                    try { out.close(); } catch (Throwable ignored) {}
                }
            }
            state.setReadable(true, false);
        }
    }

    static boolean isRecording(Context c) {
        ensureStateFile(c);
        File f = new File(c.getFilesDir(), STATE_FILE);
        if (!f.exists()) return false;
        if (System.currentTimeMillis() - f.lastModified() > 3000L) return false;
        String state = readFirstLine(f);
        return state != null && state.startsWith("1");
    }

    static int start(Context c) {
        if (isRecording(c)) return START_ALREADY;
        RecSettings.writeRootConfig(c);
        if (!Bin.isRunning()) {
            if (!Bin.start(c)) return START_FAILED;
        }
        if (!writeCommand(c, "start")) return START_FAILED;
        scheduleTileUpdate(c, 900L);
        scheduleTileUpdate(c, 2400L);
        return START_OK;
    }

    static boolean stop(Context c) {
        if (!isRecording(c)) return false;
        boolean ok = writeCommand(c, "stop");
        scheduleTileUpdate(c, 500L);
        scheduleTileUpdate(c, 1500L);
        return ok;
    }

    private static void scheduleTileUpdate(Context c, long delayMs) {
        if (Build.VERSION.SDK_INT >= 24) {
            RecordingTileService.scheduleUpdate(c, delayMs);
        }
    }

    private static boolean writeCommand(Context c, String cmd) {
        File dir = c.getFilesDir();
        File tmp = new File(dir, CMD_FILE + ".tmp");
        File dst = new File(dir, CMD_FILE);
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            out.write((cmd + "\n").getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
            out.close();
            out = null;
            if (!tmp.renameTo(dst)) {
                dst.delete();
                if (!tmp.renameTo(dst)) return false;
            }
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            if (out != null) {
                try { out.close(); } catch (Throwable ignored) {}
            }
            if (tmp.exists()) tmp.delete();
        }
    }

    private static String readFirstLine(File f) {
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
            return reader.readLine();
        } catch (Throwable t) {
            return null;
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (Throwable ignored) {}
            }
        }
    }
}
