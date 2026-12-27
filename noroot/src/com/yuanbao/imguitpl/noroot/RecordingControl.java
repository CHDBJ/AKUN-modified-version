package com.yuanbao.imguitpl.noroot;

import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Small helper shared by the tile, shortcuts and countdown activity. */
final class RecordingControl {
    private RecordingControl() {}

    static boolean isRecording(Context c) {
        return FloatService.isRecording;
    }

    static boolean stop(Context c) {
        if (!FloatService.isRecording) return false;
        Intent i = new Intent(c, FloatService.class);
        i.setAction(FloatService.ACTION_STOP_RECORD);
        try {
            c.startService(i);
            scheduleTileUpdate(c, 200L);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static void scheduleTileUpdate(Context c, long delayMs) {
        if (Build.VERSION.SDK_INT >= 24) {
            RecordingTileService.scheduleUpdate(c, delayMs);
        }
    }
}
