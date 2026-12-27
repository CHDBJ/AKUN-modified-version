package com.yuanbao.imguitpl;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile for starting the 3-second recording countdown or stopping a recording. */
public class RecordingTileService extends TileService {
    static void scheduleUpdate(Context c, long delayMs) {
        if (Build.VERSION.SDK_INT < 24) return;
        final Context app = c.getApplicationContext();
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    TileService.requestListeningState(app,
                            new ComponentName(app, RecordingTileService.class));
                } catch (Throwable ignored) {}
            }
        }, delayMs);
    }

    @Override public void onStartListening() {
        super.onStartListening();
        updateTile();
    }

    private void updateTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean recording = RecordingControl.isRecording(this);
        tile.setState(recording ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setIcon(Icon.createWithResource(this,
                recording ? R.drawable.ic_rec_stop : R.drawable.ic_rec_start));
        tile.setLabel(getString(recording ? R.string.rec_tile_active : R.string.rec_tile_idle));
        if (Build.VERSION.SDK_INT >= 29) {
            tile.setSubtitle(getString(recording ? R.string.rec_tile_active_sub : R.string.rec_tile_idle_sub));
        }
        tile.updateTile();
    }

    @Override public void onClick() {
        super.onClick();
        if (RecordingControl.isRecording(this)) {
            RecordingControl.stop(this);
            return;
        }
        if (isLocked()) {
            unlockAndRun(new Runnable() {
                @Override public void run() { startPrep(); }
            });
            return;
        }
        startPrep();
    }

    private void startPrep() {
        Intent i = new Intent(this, RecordPrepActivity.class);
        i.setAction(RecordPrepActivity.ACTION_START);
        i.putExtra(RecordPrepActivity.EXTRA_TOKEN, RecSettings.recordToken(this));
        try {
            startActivityAndCollapse(i);
        } catch (Throwable t) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(i); } catch (Throwable ignored) {}
        }
    }
}
