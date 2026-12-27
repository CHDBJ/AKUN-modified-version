package com.yuanbao.imguitpl.noroot;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.util.Log;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class FloatService extends Service implements SensorEventListener {
    private static final String TAG = "AKUN_NR_SVC";
    public static final String ACTION_START = "com.yuanbao.imguitpl.noroot.START";
    public static final String ACTION_STOP  = "com.yuanbao.imguitpl.noroot.STOP";
    public static final String ACTION_STOP_RECORD = "com.yuanbao.imguitpl.noroot.STOP_RECORD";
    public static final String EXTRA_RESULT_CODE = "result_code";
    public static final String EXTRA_RESULT_DATA = "result_data";
    public static final String EXTRA_AUTO_RECORD = "auto_record";

    private static final String CHANNEL_ID = "akun_overlay_ch";
    private static final int NOTIF_ID = 2401;

    public static volatile boolean isRunning = false;
    public static volatile boolean hasProjection = false;

    private WindowManager wm;
    private Handler mainHandler;

    // Layer 1 (BOTTOM): Pure solid BLACK Dynamic Island pill capsule
    private View islandBgView;
    private GradientDrawable islandBgDrawable;
    private WindowManager.LayoutParams islandBgLp;

    // Layer 2 (MIDDLE): SINGLE TextureView drawing Rem bg + LiquidGlass-Cpp + ImGui (ZERO separate bg window!)
    // - menuVis == true  -> remove FLAG_NOT_TOUCHABLE (100% opaque on Android 12+, 0% bleed-through, direct touch!)
    // - menuVis == false -> add FLAG_NOT_TOUCHABLE (100% phone screen passthrough!)
    private TextureView glView;
    private WindowManager.LayoutParams glLp;
    private boolean lastMenuInteractive = false;

    // Layer 3 (TOP): Dynamic Island hit target (+10dp padding)
    private View islandHitView;
    private WindowManager.LayoutParams hitLp;
    private int lastHitX = -1, lastHitY = -1, lastHitW = -1, lastHitH = -1;
    private int lastSyncedW = -1, lastSyncedH = -1;
    private int lastRotation = -1;
    private long lastIslandTapMs = 0;

    // GL Render Thread
    private volatile boolean renderLoopRunning = false;
    private Thread renderThread;
    private volatile int screenW = 1080;
    private volatile int screenH = 2400;
    private int screenDpi = 420;
    private volatile boolean surfaceReady = false;
    private volatile SurfaceTexture pendingSurfaceTex = null;
    private volatile boolean pendingResize = false;

    // Native state buffer (17 floats)
    private final float[] stateBuf = new float[17];
    private boolean lastSecureFlag = false;

    // Optional MediaProjection (only for built-in screen recording!)
    private MediaProjection mediaProjection;
    private MediaRecorder mediaRecorder;
    private VirtualDisplay recVirtualDisplay;
    public static volatile boolean isRecording = false;
    private long recStartMs = 0;
    private File recFile;
    private Uri recUri;
    private ParcelFileDescriptor recPfd;
    private InternalAudioCapture internalAudio;
    private File internalAudioFile;
    private String internalFinalName;
    private long internalAudioStartMs;
    private long internalVideoStartMs;
    private long recVideoStartMs;
    private volatile boolean recSaving;
    private final Runnable recDurationStop = new Runnable() {
        @Override public void run() {
            if (isRecording) stopRecording();
        }
    };
    private BroadcastReceiver screenOffReceiver;

    private final Choreographer.FrameCallback frameCb = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            if (!isRunning) return;
            syncOverlayState();
            if (isRecording) {
                float elapsed = (System.currentTimeMillis() - recStartMs) / 1000.0f;
                NativeBridge.nativeSetRecState(true, elapsed);
            }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

        private SensorManager sensorManager;
    private Sensor gyroSensor;
    private final float[] rotMat = new float[9];
    private final float[] orient = new float[3];
    private boolean hasGyroBase = false;
    private float baseYaw = 0f, basePitch = 0f;

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.values == null) return;
        float rawYaw = 0f, rawPitch = 0f;
        if (event.sensor.getType() == Sensor.TYPE_GAME_ROTATION_VECTOR || event.sensor.getType() == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotMat, event.values);
            SensorManager.getOrientation(rotMat, orient);
            rawYaw = orient[2];
            rawPitch = orient[1];
        } else if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER && event.values.length >= 3) {
            rawYaw = Math.max(-1f, Math.min(1f, event.values[0] / 9.81f)) * 0.45f;
            rawPitch = Math.max(-1f, Math.min(1f, (event.values[1] - 4.5f) / 9.81f)) * 0.35f;
        }
        if (!hasGyroBase) {
            baseYaw = rawYaw;
            basePitch = rawPitch;
            hasGyroBase = true;
        }
        float dy = (rawYaw - baseYaw) * 0.85f;
        float dp = (rawPitch - basePitch) * 0.85f;
        NativeBridge.nativeSetGyro(dy, dp);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
            if (sensorManager != null) {
                gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
                if (gyroSensor == null) gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
                if (gyroSensor == null) gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                if (gyroSensor != null) {
                    sensorManager.registerListener(this, gyroSensor, SensorManager.SENSOR_DELAY_FASTEST);
                }
            }
        } catch (Throwable ignored) {}
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        mainHandler = new Handler(Looper.getMainLooper());
        updateScreenMetrics();
        try {
            screenOffReceiver = new BroadcastReceiver() {
                @Override public void onReceive(Context context, Intent intent) {
                    if (intent != null && Intent.ACTION_SCREEN_OFF.equals(intent.getAction())
                            && RecSettings.stopOnLock(FloatService.this) && isRecording) {
                        stopRecording();
                    }
                }
            };
            registerReceiver(screenOffReceiver, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        } catch (Throwable ignored) {}
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_STOP_RECORD.equals(intent.getAction())) {
            stopRecording();
            return START_STICKY;
        }

        int rc = (intent != null) ? intent.getIntExtra(EXTRA_RESULT_CODE, 0) : 0;
        Intent data = (intent != null) ? intent.getParcelableExtra(EXTRA_RESULT_DATA) : null;
        boolean wantsProj = (rc == Activity.RESULT_OK && data != null);
        boolean autoRecord = intent != null && intent.getBooleanExtra(EXTRA_AUTO_RECORD, false);

        startFgNotification(wantsProj || hasProjection);

        if (wantsProj) {
            setupMediaProjection(rc, data);
        }

        if (!isRunning) {
            isRunning = true;
            createOverlayViews();
            Choreographer.getInstance().postFrameCallback(frameCb);
        }
        if (autoRecord && wantsProj && hasProjection) {
            startRecording();
        }
        return START_STICKY;
    }

    private void startFgNotification(boolean withMediaProjectionType) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "AKUN 悬浮窗", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        b.setContentTitle("AKUN 悬浮窗运行中")
         .setContentText(withMediaProjectionType ? "内置录屏已授权" : "点击顶部灵动岛展开菜单")
         .setSmallIcon(android.R.drawable.ic_menu_view)
         .setOngoing(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            int types = 0;
            if (withMediaProjectionType) {
                types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
                if (!RecSettings.AUDIO_OFF.equals(RecSettings.audioMode(this))
                        && RecSettings.hasMicPermission(this)) {
                    types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                }
            }
            if (types != 0) {
                try {
                    startForeground(NOTIF_ID, b.build(), types);
                } catch (Throwable t) {
                    try {
                        startForeground(NOTIF_ID, b.build(),
                                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
                    } catch (Throwable t2) {
                        startForeground(NOTIF_ID, b.build());
                    }
                }
            } else {
                startForeground(NOTIF_ID, b.build());
            }
        } else {
            startForeground(NOTIF_ID, b.build());
        }
    }

    private void updateScreenMetrics() {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        screenW = Math.max(dm.widthPixels, 1);
        screenH = Math.max(dm.heightPixels, 1);
        screenDpi = (dm.densityDpi > 0) ? dm.densityDpi : 420;
    }

    private void setupMediaProjection(int resultCode, Intent data) {
        releaseProjection();
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm == null) return;
            mediaProjection = mpm.getMediaProjection(resultCode, data);
            if (mediaProjection == null) return;
            mediaProjection.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() {
                    hasProjection = false;
                    stopRecording();
                }
            }, mainHandler);
            hasProjection = true;
        } catch (Throwable t) {
            Log.e(TAG, "setupMediaProjection failed", t);
            hasProjection = false;
        }
    }

    private void releaseProjection() {
        stopRecording();
        if (mediaProjection != null) {
            try { mediaProjection.stop(); } catch (Throwable ignored) {}
            mediaProjection = null;
        }
        hasProjection = false;
    }

    private void createOverlayViews() {
        updateScreenMetrics();
        int overlayType = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        // ===== LAYER 1: Pure solid BLACK Dynamic Island pill capsule =====
        islandBgView = new View(this);
        islandBgDrawable = new GradientDrawable();
        islandBgDrawable.setColor(Color.BLACK);
        islandBgDrawable.setCornerRadius(dp(20));
        islandBgView.setBackground(islandBgDrawable);
        islandBgLp = new WindowManager.LayoutParams(
                dp(160), dp(34),
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        islandBgLp.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            islandBgLp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            islandBgLp.setFitInsetsTypes(0);
        }

        // ===== LAYER 2: SINGLE TextureView (Rem bg + LiquidGlass-Cpp + ImGui, ZERO separate bg window!) =====
        glView = new TextureView(this);
        glView.setOpaque(false);
        glView.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent event) {
                int a = event.getActionMasked();
                int mapped = -1;
                if (a == MotionEvent.ACTION_DOWN) mapped = 0;
                else if (a == MotionEvent.ACTION_UP) mapped = 1;
                else if (a == MotionEvent.ACTION_MOVE) mapped = 2;
                else if (a == MotionEvent.ACTION_CANCEL) mapped = 3;
                float rx = event.getRawX();
                float ry = event.getRawY();
                if (a == MotionEvent.ACTION_DOWN) {
                    float mx = stateBuf[9], my = stateBuf[10], mw = stateBuf[11], mh = stateBuf[12];
                    float padOut = dp(40);
                    if (mw > 60f && mh > 60f && (rx < mx - padOut || rx > mx + mw + padOut || ry < my - padOut || ry > my + mh + padOut)) {
                        long now = android.os.SystemClock.uptimeMillis();
                        if (now - lastIslandTapMs > 220) {
                            lastIslandTapMs = now;
                            NativeBridge.nativeToggleMenu();
                        }
                        return true;
                    }
                }
                if (mapped >= 0) {
                    NativeBridge.nativeTouch(mapped, rx, ry);
                }
                return true;
            }
        });
        glView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                screenW = Math.max(width, 1);
                screenH = Math.max(height, 1);
                pendingSurfaceTex = surface;
                surfaceReady = true;
                startRenderThread();
            }
            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
                if (width > 0 && height > 0) {
                    screenW = width;
                    screenH = height;
                    pendingResize = true;
                }
            }
            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
                surfaceReady = false;
                stopRenderThread();
                return true;
            }
            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture surface) {}
        });

        glLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        glLp.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            glLp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            glLp.setFitInsetsTypes(0);
        }

        // ===== LAYER 3: Dynamic Island hit target =====
        islandHitView = new View(this);
        islandHitView.setBackgroundColor(0x01000000);
        islandHitView.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    long now = android.os.SystemClock.uptimeMillis();
                    if (now - lastIslandTapMs > 220) {
                        lastIslandTapMs = now;
                        NativeBridge.nativeToggleMenu();
                    }
                    return true;
                }
                return true;
            }
        });
        hitLp = new WindowManager.LayoutParams(
                dp(260), dp(68),
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        hitLp.gravity = Gravity.TOP | Gravity.LEFT;
        hitLp.x = Math.max(0, (screenW - dp(260)) / 2);
        hitLp.y = dp(32);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            hitLp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            hitLp.setFitInsetsTypes(0);
        }

        // Strict Z-order: Island Solid Black Bg -> Single GL TextureView -> Island Hit Target
        wm.addView(islandBgView, islandBgLp);
        wm.addView(glView, glLp);
        wm.addView(islandHitView, hitLp);
    }

    private void syncOverlayState() {
        NativeBridge.nativeGetState(stateBuf);
        boolean menuVis    = stateBuf[0] > 0.5f;
        float ix           = stateBuf[2], iy = stateBuf[3], iw = stateBuf[4], ih = stateBuf[5];
        int recReq         = (int) stateBuf[6];
        boolean wantSecure = stateBuf[7] > 0.5f;
        boolean alive      = stateBuf[8] > 0.5f;
        float mw           = stateBuf[11], mh = stateBuf[12];

        if (!alive) {
            stopSelf();
            return;
        }

        int rot = wm.getDefaultDisplay().getRotation();
        if (rot != lastRotation || screenW != lastSyncedW || screenH != lastSyncedH) {
            lastRotation = rot;
            updateScreenMetrics();
            lastSyncedW = screenW;
            lastSyncedH = screenH;
            lastHitX = -1; lastHitY = -1; lastHitW = -1; lastHitH = -1;
        }

        // Keep glView interactive (and 100% OPAQUE on Android 12+!) while menu is open or animating closed
        boolean wantInteractive = menuVis || (mw > 40f && mh > 40f);
        if (wantInteractive != lastMenuInteractive) {
            lastMenuInteractive = wantInteractive;
            if (wantInteractive) {
                glLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            } else {
                glLp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            }
            try { wm.updateViewLayout(glView, glLp); } catch (Throwable ignored) {}
        }

        if (wantSecure != lastSecureFlag) {
            lastSecureFlag = wantSecure;
            if (wantSecure) {
                glLp.flags |= WindowManager.LayoutParams.FLAG_SECURE;
                hitLp.flags |= WindowManager.LayoutParams.FLAG_SECURE;
                islandBgLp.flags |= WindowManager.LayoutParams.FLAG_SECURE;
            } else {
                glLp.flags &= ~WindowManager.LayoutParams.FLAG_SECURE;
                hitLp.flags &= ~WindowManager.LayoutParams.FLAG_SECURE;
                islandBgLp.flags &= ~WindowManager.LayoutParams.FLAG_SECURE;
            }
            try { wm.updateViewLayout(glView, glLp); } catch (Throwable ignored) {}
            try { wm.updateViewLayout(islandHitView, hitLp); } catch (Throwable ignored) {}
            try { wm.updateViewLayout(islandBgView, islandBgLp); } catch (Throwable ignored) {}
        }

        if (iw > 10 && ih > 10) {
            int padX = dp(26);
            int padY = dp(22);
            int hx = Math.max(0, Math.round(ix - padX));
            int hy = Math.max(0, Math.round(iy - padY));
            int hw = Math.round(iw + padX * 2);
            int hh = Math.round(ih + padY * 2);
            if (Math.abs(hx - lastHitX) > 1 || Math.abs(hy - lastHitY) > 1
                    || Math.abs(hw - lastHitW) > 1 || Math.abs(hh - lastHitH) > 1) {
                lastHitX = hx; lastHitY = hy; lastHitW = hw; lastHitH = hh;
                hitLp.x = hx; hitLp.y = hy; hitLp.width = hw; hitLp.height = hh;
                try { wm.updateViewLayout(islandHitView, hitLp); } catch (Throwable ignored) {}
                if (islandBgView != null) {
                    islandBgLp.x = Math.max(0, Math.round(ix));
                    islandBgLp.y = Math.max(0, Math.round(iy));
                    islandBgLp.width = Math.max(1, Math.round(iw));
                    islandBgLp.height = Math.max(1, Math.round(ih));
                    islandBgDrawable.setCornerRadius(ih * 0.5f);
                    islandBgDrawable.setColor(Color.BLACK);
                    try { wm.updateViewLayout(islandBgView, islandBgLp); } catch (Throwable ignored) {}
                }
            }
        }

        if (recReq == 1) openRecordPrepFromOverlay();
        else if (recReq == 2) stopRecording();
    }

    private void openRecordPrepFromOverlay() {
        try {
            Intent i = new Intent(this, RecordPrepActivity.class);
            i.setAction(RecordPrepActivity.ACTION_START);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            NativeBridge.nativePushNotice("请用磁贴或长按图标开始录屏");
        }
    }

    private void startRecording() {
        if (isRecording || recSaving) return;
        if (!hasProjection || mediaProjection == null) {
            NativeBridge.nativePushNotice("请用磁贴或长按图标开始录屏");
            return;
        }
        String audioMode = RecSettings.audioMode(this);
        if (RecSettings.AUDIO_INTERNAL.equals(audioMode)
                && Build.VERSION.SDK_INT >= 29) {
            startInternalAudioRecording();
            return;
        }
        startNormalRecording(audioMode);
    }

    private void startNormalRecording(String audioMode) {
        int rw = screenW & ~1;
        int rh = screenH & ~1;
        int bitrate = RecSettings.bitrateMbps(this) * 1000000;
        int[] target = RecSettings.videoSize(this, screenW, screenH);
        int fps = RecSettings.fps(this);
        boolean wantMic = RecSettings.AUDIO_MIC.equals(audioMode);
        boolean micOk = wantMic && RecSettings.hasMicPermission(this);
        int[][] candidates = {
                {target[0], target[1], fps, bitrate},
                {target[0], target[1], 30, bitrate},
                {rw, rh, 30, bitrate},
                {rw, rh, 30, 8000000}
        };
        int passes = micOk ? 2 : 1;
        for (int pass = 0; pass < passes; pass++) {
            boolean useMic = micOk && pass == 0;
            for (int i = 0; i < candidates.length; i++) {
                int w = candidates[i][0];
                int h = candidates[i][1];
                int f = candidates[i][2];
                int br = candidates[i][3];
                if (tryStartRecording(w, h, f, br, useMic, false, null)) {
                    isRecording = true;
                    recStartMs = System.currentTimeMillis();
                    NativeBridge.nativeSetRecState(true, 0.0f);
                    if (wantMic && !micOk) {
                        NativeBridge.nativePushNotice("开始录屏（无麦克风权限，已静音）...");
                    } else if (useMic) {
                        NativeBridge.nativePushNotice("开始录屏（含麦克风）...");
                    } else if (wantMic) {
                        NativeBridge.nativePushNotice("开始录屏（麦克风不可用，已静音）...");
                    } else {
                        NativeBridge.nativePushNotice("开始录屏...");
                    }
                    RecordingControl.scheduleTileUpdate(this, 200L);
                    mainHandler.removeCallbacks(recDurationStop);
                    int dmin = RecSettings.durationMin(this);
                    if (dmin > 0) mainHandler.postDelayed(recDurationStop, dmin * 60000L);
                    return;
                }
            }
        }
        Log.e(TAG, "startRecording failed for all candidates");
        NativeBridge.nativePushNotice("录屏启动失败");
    }

    private void startInternalAudioRecording() {
        if (!RecSettings.hasMicPermission(this)) {
            NativeBridge.nativePushNotice("需要录音权限，本次仅录画面");
            startNormalRecording(RecSettings.AUDIO_OFF);
            return;
        }
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String finalName = "AKUN_" + ts + ".mp4";
        File audioFile = new File(getCacheDir(), "akun_rec_audio_" + ts + ".m4a");
        InternalAudioCapture capture = new InternalAudioCapture(this);
        if (!capture.start(mediaProjection, audioFile)) {
            NativeBridge.nativePushNotice("系统内声音启动失败，本次仅录画面");
            startNormalRecording(RecSettings.AUDIO_OFF);
            return;
        }
        long audioStartMs = capture.getStartTimeMs();
        int rw = screenW & ~1;
        int rh = screenH & ~1;
        int bitrate = RecSettings.bitrateMbps(this) * 1000000;
        int[] target = RecSettings.videoSize(this, screenW, screenH);
        int fps = RecSettings.fps(this);
        int[][] candidates = {
                {target[0], target[1], fps, bitrate},
                {target[0], target[1], 30, bitrate},
                {rw, rh, 30, bitrate},
                {rw, rh, 30, 8000000}
        };
        boolean started = false;
        for (int i = 0; i < candidates.length; i++) {
            int w = candidates[i][0];
            int h = candidates[i][1];
            int f = candidates[i][2];
            int br = candidates[i][3];
            if (tryStartRecording(w, h, f, br, false, true, finalName)) {
                started = true;
                break;
            }
        }
        if (!started) {
            File stopped = capture.stop();
            if (stopped != null) {
                //noinspection ResultOfMethodCallIgnored
                stopped.delete();
            }
            //noinspection ResultOfMethodCallIgnored
            audioFile.delete();
            NativeBridge.nativePushNotice("录屏启动失败");
            return;
        }
        internalAudio = capture;
        internalAudioFile = audioFile;
        internalFinalName = finalName;
        internalAudioStartMs = audioStartMs;
        internalVideoStartMs = recVideoStartMs;
        isRecording = true;
        recStartMs = System.currentTimeMillis();
        NativeBridge.nativeSetRecState(true, 0.0f);
        NativeBridge.nativePushNotice("开始录屏（含系统内声音）...");
        RecordingControl.scheduleTileUpdate(this, 200L);
        mainHandler.removeCallbacks(recDurationStop);
        int dmin = RecSettings.durationMin(this);
        if (dmin > 0) mainHandler.postDelayed(recDurationStop, dmin * 60000L);
    }

    private boolean tryStartRecording(int w, int h, int fps, int bitrate, boolean useMic,
                                      boolean tempOutput, String tempFinalName) {
        MediaRecorder mr = null;
        VirtualDisplay vd = null;
        Uri uri = null;
        ParcelFileDescriptor pfd = null;
        File file = null;
        try {
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            String fileName = tempFinalName != null
                    ? tempFinalName : "AKUN_" + ts + ".mp4";
            mr = new MediaRecorder();
            mr.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            if (useMic) {
                mr.setAudioSource(MediaRecorder.AudioSource.MIC);
            }
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            if (tempOutput) {
                File dir = getCacheDir();
                file = new File(dir, "akun_rec_video_" + ts + ".mp4");
                mr.setOutputFile(file.getAbsolutePath());
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Video.Media.DISPLAY_NAME, fileName);
                values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                values.put(MediaStore.Video.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MOVIES + "/ScreenRec");
                values.put(MediaStore.Video.Media.IS_PENDING, 1);
                uri = getContentResolver().insert(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
                if (uri == null) throw new IOException("MediaStore insert failed");
                pfd = getContentResolver().openFileDescriptor(uri, "w");
                if (pfd == null) throw new IOException("MediaStore open failed");
                mr.setOutputFile(pfd.getFileDescriptor());
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_MOVIES), "ScreenRec");
                if (!dir.exists()) dir.mkdirs();
                file = new File(dir, fileName);
                mr.setOutputFile(file.getAbsolutePath());
            }
            mr.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            mr.setVideoSize(w, h);
            mr.setVideoFrameRate(fps);
            mr.setVideoEncodingBitRate(bitrate);
            if (useMic) {
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                mr.setAudioChannels(1);
                mr.setAudioSamplingRate(44100);
                mr.setAudioEncodingBitRate(128000);
            }
            mr.prepare();
            vd = mediaProjection.createVirtualDisplay(
                    "AKUN_REC", w, h, screenDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    mr.getSurface(), null, null);
            long videoStartMs = System.currentTimeMillis();
            mr.start();
            mediaRecorder = mr;
            recVirtualDisplay = vd;
            recUri = uri;
            recPfd = pfd;
            recFile = file;
            recVideoStartMs = videoStartMs;
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "tryStartRecording " + w + "x" + h + "@" + fps
                    + " bitrate=" + bitrate + " mic=" + useMic
                    + " temp=" + tempOutput + " failed", t);
            if (vd != null) {
                try { vd.release(); } catch (Throwable ignored) {}
            }
            if (mr != null) {
                try { mr.reset(); } catch (Throwable ignored) {}
                try { mr.release(); } catch (Throwable ignored) {}
            }
            if (pfd != null) {
                try { pfd.close(); } catch (Throwable ignored) {}
            }
            if (uri != null) {
                try { getContentResolver().delete(uri, null, null); } catch (Throwable ignored) {}
            }
            if (file != null) file.delete();
            return false;
        }
    }

    private void stopRecording() {
        mainHandler.removeCallbacks(recDurationStop);
        if (recVirtualDisplay != null) {
            try { recVirtualDisplay.release(); } catch (Throwable ignored) {}
            recVirtualDisplay = null;
        }
        boolean wasRecording = isRecording;
        boolean wasInternal = internalAudio != null;
        MediaRecorder mr = mediaRecorder;
        mediaRecorder = null;
        boolean stopped = false;
        if (mr != null) {
            try { mr.stop(); stopped = true; } catch (Throwable ignored) {}
            try { mr.reset(); } catch (Throwable ignored) {}
            try { mr.release(); } catch (Throwable ignored) {}
        }

        File videoFile = recFile;
        Uri oldUri = recUri;
        ParcelFileDescriptor oldPfd = recPfd;
        File audioFile = internalAudioFile;
        String finalName = internalFinalName;
        InternalAudioCapture capture = internalAudio;
        internalAudio = null;
        long audioStartMs = internalAudioStartMs;
        long videoStartMs = internalVideoStartMs;

        if (capture != null) {
            File finalizedAudio = capture.stop();
            if (finalizedAudio != null) audioFile = finalizedAudio;
        }
        if (oldPfd != null) {
            try { oldPfd.close(); } catch (Throwable ignored) {}
        }

        recPfd = null;
        recUri = null;
        recFile = null;
        internalAudioFile = null;
        internalFinalName = null;
        internalAudioStartMs = 0L;
        internalVideoStartMs = 0L;
        isRecording = false;
        NativeBridge.nativeSetRecState(false, 0.0f);

        if (wasInternal) {
            if (videoFile != null) {
                recSaving = true;
                NativeBridge.nativePushNotice("正在保存系统内声音...");
                RecordingControl.scheduleTileUpdate(this, 200L);
                final File fVideo = videoFile;
                final File fAudio = audioFile;
                final String fName = finalName != null
                        ? finalName : "AKUN_" + System.currentTimeMillis() + ".mp4";
                final long fAudioStart = audioStartMs;
                final long fVideoStart = videoStartMs;
                new Thread(new Runnable() {
                    @Override public void run() {
                        finalizeInternalRecording(fVideo, fAudio, fName,
                                fVideoStart, fAudioStart);
                    }
                }, "AKUN_mux").start();
            } else {
                if (audioFile != null) {
                    //noinspection ResultOfMethodCallIgnored
                    audioFile.delete();
                }
                NativeBridge.nativePushNotice("录屏保存失败");
            }
        } else if (mr != null) {
            if (oldUri != null) {
                try {
                    if (stopped || wasRecording) {
                        ContentValues values = new ContentValues();
                        values.put(MediaStore.Video.Media.IS_PENDING, 0);
                        getContentResolver().update(oldUri, values, null, null);
                    } else {
                        getContentResolver().delete(oldUri, null, null);
                    }
                } catch (Throwable ignored) {}
            }
            if (wasRecording) {
                NativeBridge.nativePushNotice("已存: Movies/ScreenRec");
                RecordingControl.scheduleTileUpdate(this, 200L);
            }
        }
    }

    private boolean exportInternalToMediaStore(File source, String displayName) {
        Uri uri = null;
        InputStream in = null;
        OutputStream out = null;
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Video.Media.DISPLAY_NAME, displayName);
            values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.put(MediaStore.Video.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MOVIES + "/ScreenRec");
            }
            values.put(MediaStore.Video.Media.IS_PENDING, 1);
            uri = getContentResolver().insert(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) return false;
            in = new FileInputStream(source);
            out = getContentResolver().openOutputStream(uri);
            if (out == null) throw new IOException("openOutputStream failed");
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
            out.close();
            out = null;
            in.close();
            in = null;
            ContentValues done = new ContentValues();
            done.put(MediaStore.Video.Media.IS_PENDING, 0);
            getContentResolver().update(uri, done, null, null);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "exportInternalToMediaStore failed", t);
            if (uri != null) {
                try { getContentResolver().delete(uri, null, null); } catch (Throwable ignored) {}
            }
            return false;
        } finally {
            closedQuietly(in);
            closedQuietly(out);
        }
    }

    private static void closedQuietly(Closeable c) {
        if (c != null) {
            try { c.close(); } catch (Throwable ignored) {}
        }
    }

    private void finalizeInternalRecording(final File video, final File audio,
                                           final String finalName,
                                           final long videoStartMs,
                                           final long audioStartMs) {
        File muxed = new File(getCacheDir(),
                "akun_rec_muxed_" + System.currentTimeMillis() + ".mp4");
        boolean usedAudio = false;
        boolean hadAudio = audio != null && audio.exists() && audio.length() > 0;
        boolean exported = false;
        try {
            if (video != null && video.exists() && video.length() > 0) {
                if (hadAudio && Mp4AudioMuxer.mux(video, audio, muxed,
                        videoStartMs, audioStartMs)) {
                    usedAudio = true;
                    exported = exportInternalToMediaStore(muxed, finalName);
                } else {
                    // Mux failed (or there was no audio): preserve the video.
                    exported = exportInternalToMediaStore(video, finalName);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "finalize internal failed", t);
        } finally {
            if (video != null) {
                //noinspection ResultOfMethodCallIgnored
                video.delete();
            }
            if (audio != null) {
                //noinspection ResultOfMethodCallIgnored
                audio.delete();
            }
            //noinspection ResultOfMethodCallIgnored
            muxed.delete();
            recSaving = false;
        }
        final String notice;
        if (exported) {
            if (usedAudio) notice = "已存: Movies/ScreenRec（含系统内声音）";
            else if (hadAudio) notice = "已存: Movies/ScreenRec（声音合并失败，仅视频）";
            else notice = "已存: Movies/ScreenRec（无声）";
        } else {
            notice = "录屏保存失败";
        }
        mainHandler.post(new Runnable() {
            @Override public void run() {
                NativeBridge.nativePushNotice(notice);
                RecordingControl.scheduleTileUpdate(FloatService.this, 200L);
            }
        });
    }

    private void startRenderThread() {
        stopRenderThread();
        renderLoopRunning = true;
        renderThread = new Thread(new Runnable() {
            @Override public void run() {
                EGLDisplay eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
                int[] vers = new int[2];
                EGL14.eglInitialize(eglDisplay, vers, 0, vers, 1);

                int[] cfgAttribs = {
                        EGL14.EGL_RENDERABLE_TYPE, 0x0040,
                        EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                        EGL14.EGL_RED_SIZE, 8,
                        EGL14.EGL_GREEN_SIZE, 8,
                        EGL14.EGL_BLUE_SIZE, 8,
                        EGL14.EGL_ALPHA_SIZE, 8,
                        EGL14.EGL_DEPTH_SIZE, 0,
                        EGL14.EGL_STENCIL_SIZE, 8,
                        EGL14.EGL_NONE
                };
                EGLConfig[] configs = new EGLConfig[1];
                int[] numCfg = new int[1];
                EGL14.eglChooseConfig(eglDisplay, cfgAttribs, 0, configs, 0, 1, numCfg, 0);

                int[] ctxAttribs = { EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE };
                EGLContext eglCtx = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0);
                EGLSurface eglSurf = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], pendingSurfaceTex, new int[]{EGL14.EGL_NONE}, 0);
                EGL14.eglMakeCurrent(eglDisplay, eglSurf, eglSurf, eglCtx);
                EGL14.eglSwapInterval(eglDisplay, 1);

                NativeBridge.nativeSetFilesDir(getApplicationContext().getFilesDir().getAbsolutePath());
                NativeBridge.nativeInit(screenW, screenH);

                while (renderLoopRunning && surfaceReady) {
                    if (pendingResize) {
                        pendingResize = false;
                        NativeBridge.nativeResize(screenW, screenH);
                    }
                    boolean alive = NativeBridge.nativeRenderFrame();
                    EGL14.eglSwapBuffers(eglDisplay, eglSurf);
                    if (!alive) {
                        mainHandler.post(new Runnable() {
                            @Override public void run() { stopSelf(); }
                        });
                        break;
                    }
                }

                NativeBridge.nativeDestroyGL();
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                EGL14.eglDestroySurface(eglDisplay, eglSurf);
                EGL14.eglDestroyContext(eglDisplay, eglCtx);
                EGL14.eglTerminate(eglDisplay);
            }
        }, "AKUN_GL_Thread");
        renderThread.start();
    }

    private void stopRenderThread() {
        renderLoopRunning = false;
        if (renderThread != null) {
            try { renderThread.join(800); } catch (InterruptedException ignored) {}
            renderThread = null;
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onDestroy() {
        try {
            if (sensorManager != null) sensorManager.unregisterListener(this);
        } catch (Throwable ignored) {}
        isRunning = false;
        Choreographer.getInstance().removeFrameCallback(frameCb);
        mainHandler.removeCallbacks(recDurationStop);
        mainHandler.removeCallbacksAndMessages(null);
        try {
            if (screenOffReceiver != null) unregisterReceiver(screenOffReceiver);
        } catch (Throwable ignored) {}
        screenOffReceiver = null;
        stopRenderThread();
        releaseProjection();
        if (glView != null) {
            try { wm.removeView(glView); } catch (Throwable ignored) {}
            glView = null;
        }
        if (islandBgView != null) {
            try { wm.removeView(islandBgView); } catch (Throwable ignored) {}
            islandBgView = null;
        }
        if (islandHitView != null) {
            try { wm.removeView(islandHitView); } catch (Throwable ignored) {}
            islandHitView = null;
        }
        super.onDestroy();
    }
}
