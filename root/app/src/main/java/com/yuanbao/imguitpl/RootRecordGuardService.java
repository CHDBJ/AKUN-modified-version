package com.yuanbao.imguitpl;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import java.io.File;

/** Small foreground helper that turns recording off when the screen locks. */
public class RootRecordGuardService extends Service {
    private static final String CHANNEL_ID = "akun_rec_guard";
    private static final int NOTIF_ID = 2451;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private BroadcastReceiver screenOffReceiver;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!RecSettings.stopOnLock(RootRecordGuardService.this)) {
                stopSelf();
                return;
            }
            try {
                File state = new File(getFilesDir(), "rec_state");
                if (!state.exists()
                        || System.currentTimeMillis() - state.lastModified() > 6000L) {
                    stopSelf();
                    return;
                }
            } catch (Throwable ignored) {}
            handler.postDelayed(this, 1500L);
        }
    };

    static void ensureRunning(Context c) {
        if (c == null || !RecSettings.stopOnLock(c)) return;
        try {
            Intent i = new Intent(c, RootRecordGuardService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable ignored) {}
    }

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "AKUN 锁屏停止录制", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setContentTitle("AKUN 录屏守护")
                .setContentText("锁屏时会停止录屏并保存")
                .setSmallIcon(R.drawable.ic_rec_start);
        try {
            startForeground(NOTIF_ID, b.build());
        } catch (Throwable ignored) {}
        try {
            screenOffReceiver = new BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) {
                    if (intent != null && Intent.ACTION_SCREEN_OFF.equals(intent.getAction())
                            && RecSettings.stopOnLock(RootRecordGuardService.this)
                            && RecordingControl.isRecording(RootRecordGuardService.this)) {
                        RecordingControl.stop(RootRecordGuardService.this);
                        stopSelf();
                    }
                }
            };
            registerReceiver(screenOffReceiver, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        } catch (Throwable ignored) {}
        handler.postDelayed(poll, 1200L);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        try {
            if (screenOffReceiver != null) unregisterReceiver(screenOffReceiver);
        } catch (Throwable ignored) {}
        screenOffReceiver = null;
        super.onDestroy();
    }
}
