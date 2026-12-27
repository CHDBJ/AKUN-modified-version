package com.yuanbao.imguitpl;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * Runs the audio half of a Root low-level recording (screenrecord stays in the
 * native process). It captures microphone or MediaProjection playback audio,
 * waits for the native video to finish, remuxes both tracks and exports the
 * final file to Movies/ScreenRec.
 *
 * Audio capture / mux follow the public MediaProjection + AudioRecord pipeline;
 * references are listed in THIRD_PARTY_NOTICES.md:
 *   AOSP ScreenInternalAudioRecorder.java (Apache-2.0),
 *   Zash60/Zrec RecordingEngine.kt (MIT),
 *   yepgoryo/CaptureCap AudioPlaybackRecorder.kt (MIT),
 *   IcradleInnovationsLtd/FluxRecorder AudioRecorder.kt (MIT).
 */
public class RootAudioService extends Service {
    private static final String TAG = "AKUN_ROOT_AUDIO";
    public static final String ACTION_START = "com.yuanbao.imguitpl.action.ROOT_AUDIO_START";
    public static final String EXTRA_MODE = "audio_mode";
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_RESULT_DATA = "result_data";
    private static final String CHANNEL_ID = "akun_root_audio_ch";
    private static final int NOTIF_ID = 2471;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private MediaProjection mediaProjection;
    private InternalAudioCapture internalCapture;
    private MediaRecorder micRecorder;
    private File micFile;
    private File audioFile;
    private File resultFile;
    private File startFile;
    private File noticeFile;
    private String audioMode = RecSettings.AUDIO_OFF;
    private long audioStartMs;
    private volatile boolean sessionRunning;
    private volatile boolean releasingProjection;
    private volatile boolean projectionStoppedByUser;

    @Override public void onCreate() {
        super.onCreate();
        resultFile = new File(getFilesDir(), "rec_result");
        startFile = new File(getFilesDir(), "rec_start_ms");
        noticeFile = new File(getFilesDir(), "rec_notice");
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || !ACTION_START.equals(intent.getAction())) {
            return START_NOT_STICKY;
        }
        if (sessionRunning) return START_NOT_STICKY;
        String mode = intent.getStringExtra(EXTRA_MODE);
        if (!RecSettings.AUDIO_MIC.equals(mode)
                && !RecSettings.AUDIO_INTERNAL.equals(mode)) {
            mode = RecSettings.audioMode(this);
        }
        audioMode = mode;
        int type = 0;
        if (Build.VERSION.SDK_INT >= 29) {
            if (RecSettings.AUDIO_MIC.equals(mode)) {
                type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            } else if (RecSettings.AUDIO_INTERNAL.equals(mode)) {
                type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                        | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            }
        }
        startForegroundForMode(type, mode);

        if (RecSettings.AUDIO_INTERNAL.equals(mode)
                && Build.VERSION.SDK_INT >= 29) {
            try {
                MediaProjectionManager mpm = (MediaProjectionManager)
                        getSystemService(Context.MEDIA_PROJECTION_SERVICE);
                int rc = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
                Intent data = intent.getParcelableExtra(EXTRA_RESULT_DATA);
                if (mpm != null && rc == Activity.RESULT_OK && data != null) {
                    mediaProjection = mpm.getMediaProjection(rc, data);
                }
            } catch (Throwable t) {
                Log.w(TAG, "getMediaProjection failed", t);
            }
            if (mediaProjection != null) {
                mediaProjection.registerCallback(new MediaProjection.Callback() {
                    @Override public void onStop() {
                        if (releasingProjection) return;
                        projectionStoppedByUser = true;
                        try {
                            RecordingControl.stop(RootAudioService.this);
                        } catch (Throwable ignored) {}
                    }
                }, mainHandler);
            }
        }

        sessionRunning = true;
        new Thread(new Runnable() {
            @Override public void run() { runSession(); }
        }, "AKUN_root_audio").start();
        return START_NOT_STICKY;
    }

    private void startForegroundForMode(int type, String mode) {
        NotificationManager nm = (NotificationManager)
                getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "AKUN Root 录音", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setContentTitle("AKUN 正在录制声音")
                .setContentText(RecSettings.AUDIO_INTERNAL.equals(mode)
                        ? "系统内声音 · 录制中" : "麦克风 · 录制中")
                .setSmallIcon(R.drawable.ic_rec_start)
                .setOngoing(true);
        if (Build.VERSION.SDK_INT >= 29 && type != 0) {
            try {
                startForeground(NOTIF_ID, b.build(), type);
                return;
            } catch (Throwable t) {
                Log.w(TAG, "startForeground typed failed", t);
            }
        }
        try {
            startForeground(NOTIF_ID, b.build());
        } catch (Throwable ignored) {}
    }

    private void runSession() {
        File video = null;
        File audio = null;
        File muxed = null;
        String name = null;
        boolean audioReady = false;
        boolean exported = false;
        String failure = null;
        try {
            // Clear stale handoff files before a new session.
            //noinspection ResultOfMethodCallIgnored
            resultFile.delete();
            //noinspection ResultOfMethodCallIgnored
            startFile.delete();
            //noinspection ResultOfMethodCallIgnored
            noticeFile.delete();

            if (RecSettings.AUDIO_MIC.equals(audioMode)) {
                if (RecSettings.hasMicPermission(this)) {
                    micFile = new File(getCacheDir(),
                            "akun_root_mic_" + System.currentTimeMillis() + ".m4a");
                    if (startMicCapture(micFile)) {
                        audioFile = micFile;
                        audioStartMs = System.currentTimeMillis();
                        audioReady = true;
                    }
                }
            } else if (RecSettings.AUDIO_INTERNAL.equals(audioMode)
                    && Build.VERSION.SDK_INT >= 29) {
                if (mediaProjection != null && RecSettings.hasMicPermission(this)) {
                    File f = new File(getCacheDir(),
                            "akun_root_internal_" + System.currentTimeMillis() + ".m4a");
                    InternalAudioCapture cap = new InternalAudioCapture(this);
                    if (cap.start(mediaProjection, f)) {
                        internalCapture = cap;
                        audioFile = f;
                        audioStartMs = cap.getStartTimeMs();
                        audioReady = true;
                    } else {
                        //noinspection ResultOfMethodCallIgnored
                        f.delete();
                    }
                }
            }
            if (!audioReady) {
                toast("声音启动失败，将只录制画面");
            }

            int started = RecordingControl.start(this);
            if (started != RecordingControl.START_OK) {
                failure = started == RecordingControl.START_ALREADY
                        ? "正在录屏中" : "录屏启动失败";
                return;
            }
            if (!waitForNativeActive(15000L)) {
                failure = "录屏启动失败";
                RecordingControl.stop(this);
                return;
            }
            if (RecSettings.stopOnLock(this)) {
                RootRecordGuardService.ensureRunning(this);
            }
            while (sessionRunning && nativeRecordingActive()) {
                try { Thread.sleep(200L); } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (projectionStoppedByUser) {
                // onStop() already asked native to stop; the file may still finalize.
            }

            File stoppedAudio = stopAudio();
            if (stoppedAudio != null) {
                audio = stoppedAudio;
                audioFile = stoppedAudio;
            } else {
                audio = audioFile;
            }

            NativeResult result = waitForNativeResult(600000L);
            if (result == null || !result.ok
                    || result.video == null || result.video.length() == 0
                    || !new File(result.video).exists()) {
                failure = "录屏保存失败";
                return;
            }
            video = new File(result.video);
            String fallbackName = video.getName();
            if (fallbackName.startsWith("root_rec_video_")) {
                fallbackName = fallbackName.substring("root_rec_video_".length());
            }
            name = result.name != null && result.name.length() > 0
                    ? result.name : fallbackName;
            File muxedOut = new File(getCacheDir(),
                    "akun_root_muxed_" + System.currentTimeMillis() + ".mp4");
            File exportSource = video;
            boolean audioMuxed = false;
            boolean hadAudio = audio != null && audio.exists() && audio.length() > 0;
            if (hadAudio) {
                long videoStartMs = readVideoStartMs();
                if (Mp4AudioMuxer.mux(video, audio, muxedOut, videoStartMs, audioStartMs)) {
                    muxed = muxedOut;
                    exportSource = muxed;
                    audioMuxed = true;
                }
            }
            exported = exportToSdcard(exportSource, name);
            if (exported) {
                if (audioMuxed) writeNotice("已存: Movies/ScreenRec（含声音）");
                else if (hadAudio) writeNotice("已存: Movies/ScreenRec（声音合并失败，仅视频）");
                else writeNotice("已存: Movies/ScreenRec（无声）");
            } else {
                writeNotice("录屏保存失败");
            }
        } catch (Throwable t) {
            Log.w(TAG, "session failed", t);
            failure = "录屏保存失败";
        } finally {
            if (failure != null) {
                writeNotice(failure);
                toast(failure);
            }
            if (video != null && video.exists()) {
                //noinspection ResultOfMethodCallIgnored
                video.delete();
            }
            if (audio != null && audio.exists()) {
                //noinspection ResultOfMethodCallIgnored
                audio.delete();
            }
            if (muxed != null && muxed.exists()) {
                //noinspection ResultOfMethodCallIgnored
                muxed.delete();
            }
            // Failure paths may leave a capture running; stop and remove it.
            File leftover = stopAudio();
            if (leftover != null) {
                //noinspection ResultOfMethodCallIgnored
                leftover.delete();
            }
            if (audioFile != null) {
                //noinspection ResultOfMethodCallIgnored
                audioFile.delete();
            }
            //noinspection ResultOfMethodCallIgnored
            micFile = null;
            sessionRunning = false;
            releaseProjection();
            stopForegroundCompat();
            stopSelf();
        }
    }

    private boolean nativeRecordingActive() {
        File f = new File(getFilesDir(), "rec_state");
        try {
            if (!f.exists()) return false;
            if (System.currentTimeMillis() - f.lastModified() > 3000L) return false;
            FileInputStream in = new FileInputStream(f);
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8));
            String line = r.readLine();
            r.close();
            return line != null && line.startsWith("1");
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean waitForNativeActive(long timeoutMs) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            if (nativeRecordingActive()) return true;
            try { Thread.sleep(150L); } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return nativeRecordingActive();
    }

    private NativeResult waitForNativeResult(long timeoutMs) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < end) {
            NativeResult r = readNativeResult();
            if (r != null) return r;
            try { Thread.sleep(200L); } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return readNativeResult();
    }

    private NativeResult readNativeResult() {
        try {
            if (!resultFile.exists()) return null;
            BufferedReader r = new BufferedReader(new InputStreamReader(
                    new FileInputStream(resultFile), StandardCharsets.UTF_8));
            NativeResult res = new NativeResult();
            String line;
            boolean sawOk = false;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("ok=")) {
                    res.ok = "1".equals(line.substring(3).trim());
                    sawOk = true;
                } else if (line.startsWith("video=")) {
                    res.video = line.substring(6).trim();
                } else if (line.startsWith("name=")) {
                    res.name = line.substring(5).trim();
                }
            }
            r.close();
            return sawOk ? res : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private long readVideoStartMs() {
        try {
            if (!startFile.exists()) return 0L;
            BufferedReader r = new BufferedReader(new InputStreamReader(
                    new FileInputStream(startFile), StandardCharsets.UTF_8));
            String line = r.readLine();
            r.close();
            return line != null ? Long.parseLong(line.trim()) : 0L;
        } catch (Throwable t) {
            return 0L;
        }
    }

    private boolean startMicCapture(File out) {
        MediaRecorder mr = null;
        try {
            mr = new MediaRecorder();
            mr.setAudioSource(MediaRecorder.AudioSource.MIC);
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            mr.setAudioChannels(1);
            mr.setAudioSamplingRate(44100);
            mr.setAudioEncodingBitRate(128000);
            mr.setOutputFile(out.getAbsolutePath());
            mr.prepare();
            mr.start();
            micRecorder = mr;
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "mic capture start failed", t);
            try { if (mr != null) { mr.reset(); mr.release(); } } catch (Throwable ignored) {}
            //noinspection ResultOfMethodCallIgnored
            out.delete();
            return false;
        }
    }

    private File stopAudio() {
        File result = null;
        if (internalCapture != null) {
            InternalAudioCapture cap = internalCapture;
            internalCapture = null;
            result = cap.stop();
        }
        if (micRecorder != null) {
            MediaRecorder mr = micRecorder;
            micRecorder = null;
            boolean ok = false;
            try { mr.stop(); ok = true; } catch (Throwable ignored) {}
            try { mr.reset(); } catch (Throwable ignored) {}
            try { mr.release(); } catch (Throwable ignored) {}
            if (ok && micFile != null && micFile.exists() && micFile.length() > 0) {
                result = micFile;
            }
        }
        return result;
    }

    private boolean exportToSdcard(File source, String name) {
        if (source == null || !source.exists() || source.length() == 0
                || name == null || name.length() == 0) return false;
        String safeName = name.replace("'", "_");
        String local = source.getAbsolutePath();
        String dest = "/sdcard/Movies/ScreenRec/" + safeName;
        String cmd = "mkdir -p /sdcard/Movies/ScreenRec && cp '" + local
                + "' '" + dest + "' && chmod 644 '" + dest
                + "' && { /system/bin/am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d 'file://"
                + dest + "' >/dev/null 2>&1 || true; }";
        boolean ok = Bin.su(cmd);
        if (ok && !dest.isEmpty()) {
            // The file now lives in shared storage; the caller deletes the
            // app-private source.
        }
        return ok;
    }

    private void writeNotice(String text) {
        if (text == null) return;
        File tmp = new File(getFilesDir(), "rec_notice.tmp");
        try {
            FileOutputStream out = new FileOutputStream(tmp);
            out.write((text + "\n").getBytes(StandardCharsets.UTF_8));
            out.close();
            if (!tmp.renameTo(noticeFile)) {
                //noinspection ResultOfMethodCallIgnored
                noticeFile.delete();
                tmp.renameTo(noticeFile);
            }
        } catch (Throwable ignored) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    private void toast(final String text) {
        mainHandler.post(new Runnable() {
            @Override public void run() {
                try {
                    Toast.makeText(getApplicationContext(), text, Toast.LENGTH_SHORT).show();
                } catch (Throwable ignored) {}
            }
        });
    }

    private void releaseProjection() {
        if (mediaProjection != null) {
            releasingProjection = true;
            try { mediaProjection.stop(); } catch (Throwable ignored) {}
            mediaProjection = null;
        }
    }

    private void stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(Service.STOP_FOREGROUND_REMOVE);
            } else {
                stopForeground(true);
            }
        } catch (Throwable ignored) {}
    }

    @Override public void onDestroy() {
        sessionRunning = false;
        if (internalCapture != null) {
            try { internalCapture.stop(); } catch (Throwable ignored) {}
            internalCapture = null;
        }
        if (micRecorder != null) {
            try { micRecorder.stop(); } catch (Throwable ignored) {}
            try { micRecorder.release(); } catch (Throwable ignored) {}
            micRecorder = null;
        }
        releaseProjection();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    private static final class NativeResult {
        boolean ok;
        String video;
        String name;
    }
}
