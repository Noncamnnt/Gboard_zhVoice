package com.noncamnnt.sogouvoice;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * 开机把常驻服务拉起来。
 *
 * <p>常驻服务一直活着，Gboard 点语音时只需要 bind + 发指令，不用再启动 Activity，
 * 键盘就不会闪。
 */
public final class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!SogouVoiceService.isKeepAliveEnabled(context)) {
            return;
        }
        try {
            Intent i = new Intent(context, SogouVoiceService.class);
            i.setAction(SogouVoiceService.ACTION_KEEPALIVE);
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(i);
            } else {
                context.startService(i);
            }
        } catch (Throwable ignored) {
        }
    }
}
