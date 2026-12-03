package com.noncamnnt.gbtweak;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.noncamnnt.sogouvoice.SogouVoiceService;

/** 模块设置和 Gboard 测试输入框。 */
public final class MainActivity extends Activity {

    private static final int REQ_MIC = 1001;

    private TextView status;
    private Button permissionButton;
    private Button modeButton;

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

        permissionButton = button("授予录音权限", view -> requestMic());
        modeButton = button("", view -> keepAlive(!SogouVoiceService.isKeepAliveEnabled(this)));
        root.addView(permissionButton);
        root.addView(modeButton);

        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private boolean hasMic() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private Button button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setOnClickListener(l);
        return b;
    }

    private void requestMic() {
        if (!hasMic()) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
        }
    }

    private void keepAlive(boolean enabled) {
        if (enabled && !hasMic()) {
            requestMic();
            return;
        }
        boolean previous = SogouVoiceService.isKeepAliveEnabled(this);
        try {
            SogouVoiceService.setKeepAliveEnabled(this, enabled);
            Intent intent = new Intent(this, SogouVoiceService.class);
            if (enabled) {
                intent.setAction(SogouVoiceService.ACTION_KEEPALIVE);
                startForegroundService(intent);
            } else {
                intent.setAction(SogouVoiceService.ACTION_STOP_KEEPALIVE);
                startService(intent);
            }
        } catch (RuntimeException e) {
            SogouVoiceService.setKeepAliveEnabled(this, previous);
            Toast.makeText(this, "切换语音模式失败", Toast.LENGTH_SHORT).show();
        }
        refresh();
    }

    private void refresh() {
        boolean mic = hasMic();
        boolean keepAlive = SogouVoiceService.isKeepAliveEnabled(this);
        permissionButton.setVisibility(mic ? View.GONE : View.VISIBLE);
        modeButton.setText(keepAlive ? "切换到按需录音" : "开启语音常驻（可选）");
        status.setText("录音权限：" + (mic ? "已授予" : "未授予")
                + "\n语音模式：" + (keepAlive ? "常驻" : "按需")
                + "\n\n安装或更新后，请在下方测试框弹出一次 Gboard。"
                + "快捷按钮的位置可在 Gboard 工具栏的编辑页调整。");
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        refresh();
    }
}
