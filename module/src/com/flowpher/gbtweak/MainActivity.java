package com.flowpher.gbtweak;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 模块自带的设置面板。
 *
 * <p>它自己也承载语音服务：不用再单独装桥接 App。这里负责
 * ① 授予录音权限 ② 开启常驻（之后键盘里点语音不会再闪）。
 */
public final class MainActivity extends Activity {

    private static final String GB = "com.google.android.inputmethod.latin";
    private static final int REQ_MIC = 1001;

    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(56, 96, 56, 56);

        TextView title = new TextView(this);
        title.setText("Gboard 增强");
        title.setTextSize(22);
        root.addView(title);

        status = new TextView(this);
        status.setTextSize(14);
        status.setPadding(0, 24, 0, 32);
        root.addView(status);

        // 方便在真机上直接验证输入法效果（也是我这边 adb 自动化测试的落点）
        android.widget.EditText box = new android.widget.EditText(this);
        box.setHint("在这里试打字 / 试语音");
        box.setTextSize(16);
        root.addView(box, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        // 打开面板就直接聚焦并弹出键盘（方便自测，也方便 adb 自动化）
        box.requestFocus();
        final android.widget.EditText boxRef = box;
        box.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    android.view.inputmethod.InputMethodManager imm =
                            (android.view.inputmethod.InputMethodManager)
                                    getSystemService(INPUT_METHOD_SERVICE);
                    imm.showSoftInput(boxRef, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                } catch (Throwable ignored) {
                }
            }
        }, 300);

        root.addView(button("① 授予录音权限", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestMic();
            }
        }));
        root.addView(button("② 开启常驻语音服务（可选）", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                keepAlive(true);
            }
        }));
        root.addView(button("③ 切换到按需录音", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                keepAlive(false);
            }
        }));
        root.addView(button("④ 繁體 ↔ 簡體", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                send("com.flowpher.gbtweak.TOGGLE");
            }
        }));
        root.addView(button("⑥ 允许悬浮窗（语音条显示兜底）", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(
                            android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            android.net.Uri.parse("package:" + getPackageName())));
                } catch (Throwable t) {
                    Toast.makeText(MainActivity.this, "系统不支持该设置页",
                            Toast.LENGTH_SHORT).show();
                }
            }
        }));
        root.addView(button("⑦ 菜单项置顶", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                send("com.flowpher.gbtweak.MENU_TOP");
            }
        }));
        root.addView(button("⑧ 菜单项置底", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                send("com.flowpher.gbtweak.MENU_BOTTOM");
            }
        }));
        root.addView(button("⑨ 查询状态", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                send("com.flowpher.gbtweak.STATUS");
            }
        }));

        setContentView(root);
        refresh();
    }

    private boolean hasMic() {
        return Build.VERSION.SDK_INT < 23
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setOnClickListener(l);
        return b;
    }

    private void requestMic() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
        } else {
            refresh();
            Toast.makeText(this, "录音权限已就绪", Toast.LENGTH_SHORT).show();
        }
    }

    private void keepAlive(boolean on) {
        if (on && !hasMic()) {
            Toast.makeText(this, "先授予录音权限", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            com.flowpher.sogouvoice.SogouVoiceService.setKeepAliveEnabled(this, on);
            Intent i = new Intent(this, com.flowpher.sogouvoice.SogouVoiceService.class);
            if (on) {
                i.setAction(com.flowpher.sogouvoice.SogouVoiceService.ACTION_KEEPALIVE);
                startForegroundService(i);
                Toast.makeText(this, "常驻已开启", Toast.LENGTH_SHORT).show();
            } else {
                i.setAction(com.flowpher.sogouvoice.SogouVoiceService.ACTION_STOP_KEEPALIVE);
                startService(i);
                Toast.makeText(this, "已切换到按需录音", Toast.LENGTH_SHORT).show();
            }
            refresh();
        } catch (Throwable t) {
            Toast.makeText(this, "操作失败：" + t.getClass().getSimpleName(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void send(String action) {
        Intent i = new Intent(action);
        i.setPackage(GB);
        sendBroadcast(i);
        Toast.makeText(this, "已发送：" + action.replace("com.flowpher.gbtweak.", ""),
                Toast.LENGTH_SHORT).show();
    }

    private void refresh() {
        boolean mic = Build.VERSION.SDK_INT < 23
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        status.setText("录音权限：" + (mic ? "已授予" : "未授予")
                + "\n语音模式：" + (com.flowpher.sogouvoice.SogouVoiceService.isKeepAliveEnabled(this) ? "常驻" : "按需")
                + "\n悬浮窗：" + (android.provider.Settings.canDrawOverlays(this) ? "已允许" : "未允许")
                + "\n\n安装或更新后，在下方测试框弹出一次 Gboard 即可。"
                + "按需模式只在点击语音后连接，结束后自动断开。");
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        refresh();
    }
}
