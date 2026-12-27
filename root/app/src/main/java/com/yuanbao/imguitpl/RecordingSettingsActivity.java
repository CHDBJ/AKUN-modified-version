package com.yuanbao.imguitpl;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Simple settings page for the AKUN screen recorder. */
public class RecordingSettingsActivity extends Activity {
    private static final int REQ_MIC = 6101;
    private static final boolean SHOW_MIC = true;

    private TextView resValue;
    private TextView bitrateValue;
    private TextView fpsValue;
    private TextView durationValue;
    private TextView lockValue;
    private TextView micValue;
    private String pendingAudioMode = RecSettings.AUDIO_OFF;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.setStatusBarColor(Color.parseColor("#0D0F14"));
        w.setNavigationBarColor(Color.parseColor("#0D0F14"));
        setContentView(buildUi());
        refreshValues();
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0D0F14"));
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(30));
        scroll.addView(root, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView back = new TextView(this);
        back.setText("‹ 返回");
        back.setTextColor(Color.parseColor("#5AA9FF"));
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        back.setPadding(0, dp(4), dp(8), dp(8));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        root.addView(back);

        TextView title = new TextView(this);
        title.setText("录屏设置");
        title.setTextColor(Color.parseColor("#F5F7FA"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(0, dp(6), 0, dp(6));
        root.addView(title);

        addSection(root, "录制参数");
        LinearLayout params = addCard(root);
        resValue = addRow(params, "分辨率", "视频的宽高像素，越高越清晰", new View.OnClickListener() {
            @Override public void onClick(View v) { pickResolution(); }
        });
        bitrateValue = addRow(params, "视频画质", "码率越高越清晰，生成的文件也越大", new View.OnClickListener() {
            @Override public void onClick(View v) { pickBitrate(); }
        });
        fpsValue = addRow(params, "帧数", "每秒录制的帧数，越高画面越流畅", new View.OnClickListener() {
            @Override public void onClick(View v) { pickFps(); }
        });
        if (SHOW_MIC) {
            micValue = addRow(params, "声音来源", "可选麦克风或系统内声音；系统内声音会请求授权", new View.OnClickListener() {
                @Override public void onClick(View v) { pickMic(); }
            });
        }
        durationValue = addRow(params, "录制时长", "达到时间会自动停止并保存，可选不限", new View.OnClickListener() {
            @Override public void onClick(View v) { pickDuration(); }
        });

        addSection(root, "录制选项");
        LinearLayout options = addCard(root);
        lockValue = addRow(options, "锁屏时停止录制", "进入锁屏界面时结束录屏并保存", new View.OnClickListener() {
            @Override public void onClick(View v) { pickStopOnLock(); }
        });

        TextView note = new TextView(this);
        note.setText("Root 底层模式使用本机 screenrecord 分段抓屏并无损合并，支持超过 3 分钟；帧率是否可调取决于系统 screenrecord。麦克风需要录音权限；系统内声音仅 Android 10+，每次录制开始时会额外请求一次系统录屏授权用于采集声音。");
        note.setTextColor(Color.parseColor("#6F7A8C"));
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        note.setLineSpacing(dp(3), 1.0f);
        note.setPadding(dp(2), dp(18), dp(2), 0);
        root.addView(note);
        return scroll;
    }

    private void addSection(LinearLayout parent, String text) {
        TextView section = new TextView(this);
        section.setText(text);
        section.setTextColor(Color.parseColor("#8F98AA"));
        section.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        section.setPadding(dp(4), dp(20), 0, dp(8));
        parent.addView(section);
    }

    private LinearLayout addCard(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(2), dp(14), dp(2));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#161A22"));
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), Color.parseColor("#242B37"));
        card.setBackground(bg);
        parent.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private TextView addRow(LinearLayout card, String title, String subtitle, View.OnClickListener click) {
        if (card.getChildCount() > 0) {
            View line = new View(this);
            line.setBackgroundColor(Color.parseColor("#242B37"));
            card.addView(line, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(13), 0, dp(13));
        row.setClickable(true);
        row.setOnClickListener(click);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.parseColor("#F5F7FA"));
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        texts.addView(tvTitle);

        TextView tvSub = new TextView(this);
        tvSub.setText(subtitle);
        tvSub.setTextColor(Color.parseColor("#8F98AA"));
        tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvSub.setPadding(0, dp(3), 0, 0);
        texts.addView(tvSub);

        TextView value = new TextView(this);
        value.setTextColor(Color.parseColor("#5AA9FF"));
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        value.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        value.setPadding(dp(10), 0, dp(2), 0);
        row.addView(value);

        card.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return value;
    }

    private void refreshValues() {
        int ri = indexOf(RecSettings.RES_VALUES, RecSettings.resolution(this));
        if (resValue != null) resValue.setText(RecSettings.RES_LABELS[Math.max(0, ri)]);
        if (bitrateValue != null) bitrateValue.setText(RecSettings.bitrateMbps(this) + " Mbps");
        if (fpsValue != null) fpsValue.setText(RecSettings.fps(this) + " FPS");
        int di = indexOf(RecSettings.DURATIONS, RecSettings.durationMin(this));
        if (durationValue != null) durationValue.setText(RecSettings.DURATION_LABELS[Math.max(0, di)]);
        if (lockValue != null) lockValue.setText(RecSettings.stopOnLock(this) ? "开启" : "关闭");
        if (micValue != null) {
            String mode = RecSettings.audioMode(this);
            if (RecSettings.AUDIO_MIC.equals(mode)) micValue.setText("麦克风");
            else if (RecSettings.AUDIO_INTERNAL.equals(mode)) micValue.setText("系统内声音");
            else micValue.setText("关闭");
        }
    }

    private void afterChange() {
        RecSettings.writeRootConfig(this);
        refreshValues();
    }

    private void pickResolution() {
        showChoices("分辨率", RecSettings.RES_LABELS,
                indexOf(RecSettings.RES_VALUES, RecSettings.resolution(this)),
                new OnChoice() {
                    @Override public void onChoice(int i) {
                        RecSettings.setResolution(RecordingSettingsActivity.this, RecSettings.RES_VALUES[i]);
                    }
                });
    }

    private void pickBitrate() {
        final String[] labels = new String[RecSettings.BITRATES.length];
        for (int i = 0; i < labels.length; i++) labels[i] = RecSettings.BITRATES[i] + " Mbps";
        int cur = indexOf(RecSettings.BITRATES, RecSettings.bitrateMbps(this));
        showChoices("视频画质", labels, cur, new OnChoice() {
            @Override public void onChoice(int i) {
                RecSettings.setBitrateMbps(RecordingSettingsActivity.this, RecSettings.BITRATES[i]);
            }
        });
    }

    private void pickFps() {
        final String[] labels = new String[RecSettings.FPS_VALUES.length];
        for (int i = 0; i < labels.length; i++) labels[i] = RecSettings.FPS_VALUES[i] + " FPS";
        int cur = indexOf(RecSettings.FPS_VALUES, RecSettings.fps(this));
        showChoices("帧数", labels, cur, new OnChoice() {
            @Override public void onChoice(int i) {
                RecSettings.setFps(RecordingSettingsActivity.this, RecSettings.FPS_VALUES[i]);
            }
        });
    }

    private void pickDuration() {
        int cur = indexOf(RecSettings.DURATIONS, RecSettings.durationMin(this));
        showChoices("录制时长", RecSettings.DURATION_LABELS, cur, new OnChoice() {
            @Override public void onChoice(int i) {
                RecSettings.setDurationMin(RecordingSettingsActivity.this, RecSettings.DURATIONS[i]);
            }
        });
    }

    private void pickStopOnLock() {
        showChoices("锁屏时停止录制", new String[]{"关闭", "开启"},
                RecSettings.stopOnLock(this) ? 1 : 0, new OnChoice() {
                    @Override public void onChoice(int i) {
                        RecSettings.setStopOnLock(RecordingSettingsActivity.this, i == 1);
                    }
                });
    }

    private void pickMic() {
        final boolean internal = RecSettings.internalSupported();
        final String[] labels = internal
                ? new String[]{"关闭", "麦克风", "系统内声音"}
                : new String[]{"关闭", "麦克风"};
        final String[] modes = internal
                ? new String[]{RecSettings.AUDIO_OFF, RecSettings.AUDIO_MIC, RecSettings.AUDIO_INTERNAL}
                : new String[]{RecSettings.AUDIO_OFF, RecSettings.AUDIO_MIC};
        String current = RecSettings.audioMode(this);
        int checked = 0;
        for (int i = 0; i < modes.length; i++) {
            if (modes[i].equals(current)) { checked = i; break; }
        }
        showChoices("声音来源", labels, checked, new OnChoice() {
                    @Override public void onChoice(int i) {
                        String wanted = modes[i];
                        if (!RecSettings.AUDIO_OFF.equals(wanted)
                                && !RecSettings.hasMicPermission(RecordingSettingsActivity.this)) {
                            pendingAudioMode = wanted;
                            if (Build.VERSION.SDK_INT >= 23) {
                                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                            }
                        } else {
                            RecSettings.setAudioMode(RecordingSettingsActivity.this, wanted);
                        }
                    }
                });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MIC) {
            boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            RecSettings.setAudioMode(this, granted ? pendingAudioMode : RecSettings.AUDIO_OFF);
            pendingAudioMode = RecSettings.AUDIO_OFF;
            if (!granted) Toast.makeText(this, "未授予录音权限", Toast.LENGTH_SHORT).show();
            afterChange();
        }
    }

    private void showChoices(String title, final String[] labels, int checked, final OnChoice cb) {
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle(title);
        b.setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface dialog, int which) {
                cb.onChoice(which);
                dialog.dismiss();
                afterChange();
            }
        });
        b.setNegativeButton("取消", null);
        b.show();
    }

    private interface OnChoice {
        void onChoice(int index);
    }

    private static int indexOf(String[] arr, String value) {
        if (arr == null) return 0;
        for (int i = 0; i < arr.length; i++) {
            if (TextUtils.equals(arr[i], value)) return i;
        }
        return 0;
    }

    private static int indexOf(int[] arr, int value) {
        if (arr == null) return 0;
        for (int i = 0; i < arr.length; i++) {
            if (arr[i] == value) return i;
        }
        return 0;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
