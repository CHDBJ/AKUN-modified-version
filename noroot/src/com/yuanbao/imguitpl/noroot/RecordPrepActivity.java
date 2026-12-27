package com.yuanbao.imguitpl.noroot;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** 3-second countdown, then the system screen-capture consent dialog. */
public class RecordPrepActivity extends Activity {
    public static final String ACTION_START = "com.yuanbao.imguitpl.noroot.action.RECORD_PREP_START";
    public static final String ACTION_STOP = "com.yuanbao.imguitpl.noroot.action.RECORD_PREP_STOP";
    private static final int COUNTDOWN_SECONDS = 3;
    private static final int REQ_PROJECTION = 5101;
    private static final int REQ_STORAGE = 5103;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView countdownText;
    private TextView cancelButton;
    private TextView startNowButton;
    private int remaining = COUNTDOWN_SECONDS;
    private boolean started = false;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (isFinishing() || started) return;
            remaining--;
            if (remaining <= 0) {
                beginRecording();
            } else {
                updateCountdown();
                handler.postDelayed(this, 1000L);
            }
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String action = getIntent() != null ? getIntent().getAction() : null;
        if (ACTION_STOP.equals(action)) {
            boolean was = RecordingControl.isRecording(this);
            RecordingControl.stop(this);
            Toast.makeText(this, was ? "正在停止录屏" : "当前未在录屏", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        if (!ACTION_START.equals(action)) {
            finish();
            return;
        }
        if (RecordingControl.isRecording(this)) {
            Toast.makeText(this, "正在录屏中", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "请先授予悬浮窗权限", Toast.LENGTH_SHORT).show();
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Throwable ignored) {}
            finish();
            return;
        }
        setFinishOnTouchOutside(false);
        Window window = getWindow();
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        buildUi();
        handler.postDelayed(tick, 1000L);
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0x99000000);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(24), dp(22), dp(24), dp(18));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#161A22"));
        cardBg.setCornerRadius(dp(24));
        cardBg.setStroke(dp(1), Color.parseColor("#2A303E"));
        card.setBackground(cardBg);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        cardLp.leftMargin = dp(28);
        cardLp.rightMargin = dp(28);
        root.addView(card, cardLp);

        TextView title = new TextView(this);
        title.setText("准备录屏");
        title.setTextColor(Color.parseColor("#F5F7FA"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        card.addView(title);

        countdownText = new TextView(this);
        countdownText.setTextColor(Color.parseColor("#5AA9FF"));
        countdownText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        countdownText.setTypeface(Typeface.DEFAULT_BOLD);
        countdownText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        countLp.topMargin = dp(12);
        card.addView(countdownText, countLp);

        TextView hint = new TextView(this);
        hint.setText("倒计时结束会弹出系统录屏授权\n确认后开始录制");
        hint.setTextColor(Color.parseColor("#8F98AA"));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(8);
        card.addView(hint, hintLp);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(18);
        card.addView(buttons, rowLp);

        cancelButton = makeButton("取消", "#1D2430", "#F5F7FA");
        cancelButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cancelLp.rightMargin = dp(8);
        buttons.addView(cancelButton, cancelLp);

        startNowButton = makeButton("立即开始", "#2E7DFF", "#FFFFFF");
        startNowButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { beginRecording(); }
        });
        buttons.addView(startNowButton, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        updateCountdown();
        setContentView(root);
    }

    private TextView makeButton(String text, String bgColor, String textColor) {
        TextView button = new TextView(this);
        button.setText(text);
        button.setTextColor(Color.parseColor(textColor));
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(16), dp(13), dp(16), dp(13));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgColor));
        bg.setCornerRadius(dp(16));
        button.setBackground(bg);
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    private void updateCountdown() {
        if (countdownText != null) countdownText.setText(remaining + " 秒后开始录屏");
    }

    private void beginRecording() {
        if (started) return;
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT <= 28
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
            return;
        }
        started = true;
        handler.removeCallbacks(tick);
        if (cancelButton != null) cancelButton.setEnabled(false);
        if (startNowButton != null) {
            startNowButton.setEnabled(false);
            startNowButton.setText("请授权…");
        }
        if (countdownText != null) countdownText.setText("请授权录屏…");
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm == null) {
                Toast.makeText(this, "无法获取录屏服务", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_PROJECTION);
        } catch (Throwable t) {
            Toast.makeText(this, "无法打开录屏授权", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STORAGE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                beginRecording();
            } else {
                Toast.makeText(this, "需要存储权限才能保存录屏", Toast.LENGTH_SHORT).show();
                finish();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PROJECTION) return;
        if (resultCode == RESULT_OK && data != null) {
            Intent svc = new Intent(this, FloatService.class);
            svc.setAction(FloatService.ACTION_START);
            svc.putExtra(FloatService.EXTRA_RESULT_CODE, resultCode);
            svc.putExtra(FloatService.EXTRA_RESULT_DATA, data);
            svc.putExtra(FloatService.EXTRA_AUTO_RECORD, true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svc);
            } else {
                startService(svc);
            }
            Toast.makeText(this, "开始录屏", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "未授权录屏", Toast.LENGTH_SHORT).show();
        }
        finish();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
