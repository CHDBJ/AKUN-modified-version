package com.yuanbao.imguitpl;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

/**
 * 极简主页：只做两件事——开启 / 关闭悬浮窗。
 * 覆盖安装后由 UpdateReceiver 自动把运行中的悬浮窗换成新版，这里无需任何额外操作。
 */
public class MainActivity extends Activity {
    private static final int REQ_READ_MEDIA = 6202;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (handleRecordShortcut(getIntent())) return;
        hideSystemBars();
        setContentView(R.layout.activity_main);

        findViewById(R.id.btnStart).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startFloat(); }
        });
        findViewById(R.id.btnClose).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeFloat(); }
        });
        findViewById(R.id.btnRecSettings).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, RecordingSettingsActivity.class));
            }
        });
        findViewById(R.id.btnOpenRecordings).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= 23
                        && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{
                            Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_READ_MEDIA);
                } else {
                    RecordingFiles.openLatest(MainActivity.this);
                }
            }
        });
        findViewById(R.id.btnPickWallpaper).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivityForResult(CustomImages.pickIntent(), CustomImages.REQ_WALLPAPER);
            }
        });
        findViewById(R.id.btnPickAvatar).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivityForResult(CustomImages.pickIntent(), CustomImages.REQ_AVATAR);
            }
        });
        findViewById(R.id.btnResetCustom).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                CustomImages.clear(MainActivity.this);
                Toast.makeText(MainActivity.this, R.string.custom_reset_done, Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleRecordShortcut(intent);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_READ_MEDIA) {
            // Even when denied, openLatest falls back to the folder / picker.
            RecordingFiles.openLatest(this);
        }
    }

    private boolean handleRecordShortcut(Intent intent) {
        if (intent == null) return false;
        String action = intent.getAction();
        if (RecordPrepActivity.ACTION_START.equals(action) || RecordPrepActivity.ACTION_STOP.equals(action)) {
            Intent prep = new Intent(this, RecordPrepActivity.class);
            prep.setAction(action);
            prep.putExtra(RecordPrepActivity.EXTRA_TOKEN, RecSettings.recordToken(this));
            startActivity(prep);
            finish();
            return true;
        }
        return false;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final int req = requestCode;
        final Uri uri = data.getData();
        if (req != CustomImages.REQ_WALLPAPER && req != CustomImages.REQ_AVATAR) return;
        new Thread(new Runnable() {
            @Override public void run() {
                final boolean ok;
                if (req == CustomImages.REQ_WALLPAPER) {
                    ok = CustomImages.saveWallpaper(getApplicationContext(), uri);
                } else {
                    ok = CustomImages.saveAvatar(getApplicationContext(), uri);
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        final int msg;
                        if (!ok) msg = R.string.custom_failed;
                        else if (req == CustomImages.REQ_WALLPAPER) msg = R.string.custom_wallpaper_done;
                        else msg = R.string.custom_avatar_done;
                        Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }).start();
    }

    private void startFloat() {
        new Thread(new Runnable() {
            @Override public void run() {
                // 先清掉可能残留的旧进程，再用当前 APK 的 ELF 启动
                Bin.killOld();
                try { Thread.sleep(300); } catch (InterruptedException ignored) {}
                final boolean ok = Bin.start(MainActivity.this);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(MainActivity.this,
                                ok ? R.string.started : R.string.no_root,
                                Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }).start();
    }

    private void closeFloat() {
        new Thread(new Runnable() {
            @Override public void run() {
                final boolean ok = Bin.killOld();
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(MainActivity.this,
                                ok ? R.string.closed : R.string.not_running,
                                Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }).start();
    }

    private void hideSystemBars() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                android.view.WindowInsetsController ctrl = getWindow().getInsetsController();
                if (ctrl != null) {
                    ctrl.hide(android.view.WindowInsets.Type.statusBars() | android.view.WindowInsets.Type.navigationBars());
                    ctrl.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                }
            } else {
                getWindow().getDecorView().setSystemUiVisibility(
                        android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                | android.view.View.SYSTEM_UI_FLAG_FULLSCREEN);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

}
