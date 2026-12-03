package com.noncamnnt.sogouvoice;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;

import com.noncamnnt.sogou.SogouAsrClient;

import java.util.Arrays;

/** One voice session per Gboard binding, with an optional foreground standby mode. */
public final class SogouVoiceService extends Service {
    public static final String ACTION_KEEPALIVE = "com.noncamnnt.sogouvoice.KEEPALIVE";
    public static final String ACTION_STOP_KEEPALIVE = "com.noncamnnt.sogouvoice.STOP_KEEPALIVE";

    private static final int MSG_HELLO = 1;
    private static final int MSG_TEXT = 2;
    private static final int MSG_RECORD_START = 3;
    private static final int MSG_RECORD_STOP = 4;
    private static final int MSG_STATE = 5;
    private static final int MSG_SESSION_ENDED = 6;
    private static final String GBOARD = "com.google.android.inputmethod.latin";
    private static final String PREFS = "sogou_voice";
    private static final String KEEPALIVE = "keepalive";
    private static final String TAG = "SogouVoiceSvc";
    private static final int NOTIF_ID = 0x5A01;
    private static final String CHANNEL = "sogou_voice";

    private volatile boolean running;
    private volatile SogouAsrClient client;
    private Messenger toClient;
    private Thread worker;

    private final Messenger incoming = new Messenger(new Handler(Looper.getMainLooper()) {
        @Override
        public void handleMessage(Message msg) {
            if (!isGboard(msg.sendingUid)) {
                return;
            }
            switch (msg.what) {
                case MSG_HELLO:
                    toClient = msg.replyTo;
                    sendState(toClient, "已连接");
                    break;
                case MSG_RECORD_START:
                    startSession();
                    break;
                case MSG_RECORD_STOP:
                    running = false;
                    break;
                default:
                    break;
            }
        }
    });

    public static boolean isKeepAliveEnabled(Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEEPALIVE, false);
    }

    public static void setKeepAliveEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEEPALIVE, enabled).apply();
    }

    private boolean isGboard(int uid) {
        try {
            return getPackageManager().getPackageUid(GBOARD, 0) == uid;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return incoming.getBinder();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        toClient = null;
        cancelSession();
        return super.onUnbind(intent);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP_KEEPALIVE.equals(action)) {
            cancelSession();
        }
        if (!isKeepAliveEnabled(this) || (intent != null && !ACTION_KEEPALIVE.equals(action))
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        try {
            startForeground(NOTIF_ID, buildStandbyNotification());
            return START_STICKY;
        } catch (RuntimeException e) {
            Log.w(TAG, "无法启动常驻服务", e);
            stopSelf(startId);
            return START_NOT_STICKY;
        }
    }

    private Notification buildStandbyNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL, "语音输入",
                NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
        PendingIntent open = PendingIntent.getActivity(this, 2,
                new Intent(this, com.noncamnnt.gbtweak.MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL)
                .setContentTitle("搜狗语音输入")
                .setContentText("常驻中，等待语音指令")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(open)
                .setOngoing(true)
                .build();
    }

    private synchronized void startSession() {
        Messenger reply = toClient;
        if (reply == null) {
            return;
        }
        if (worker != null) {
            sendState(reply, "录音异常：上一轮仍在结束");
            send(reply, MSG_SESSION_ENDED, null);
            return;
        }
        running = true;
        worker = new Thread(() -> recordLoop(reply), "sogou-voice-rec");
        worker.start();
    }

    private void cancelSession() {
        running = false;
        SogouAsrClient active = client;
        if (active != null) {
            active.close();
        }
    }

    private void recordLoop(Messenger reply) {
        AudioRecord recorder = null;
        SogouAsrClient asr = new SogouAsrClient();
        client = asr;
        try {
            if (!running) {
                return;
            }
            recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 16000);
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                sendState(reply, "无法打开麦克风");
                return;
            }
            recorder.startRecording();
            byte[] audio = new byte[3200];
            int count = readAudio(recorder, audio);
            if (Build.VERSION.SDK_INT >= 29) {
                AudioRecordingConfiguration config = recorder.getActiveRecordingConfiguration();
                if (config != null && config.isClientSilenced()) {
                    sendState(reply, "系统已静音，请试用常驻模式");
                    return;
                }
            }
            if (!running) {
                return;
            }

            asr.start(new SogouAsrClient.Listener() {
                @Override
                public void onPartial(String text) {
                    if (client == asr && running) {
                        deliver(reply, text, false);
                    }
                }

                @Override
                public void onFinal(String text) {
                    if (client == asr) {
                        deliver(reply, text, true);
                        running = false;
                    }
                }

                @Override
                public void onError(Throwable t) {
                    if (client == asr && running) {
                        Log.w(TAG, "识别失败", t);
                        sendState(reply, "识别失败：" + t.getMessage());
                        running = false;
                    }
                }

                @Override
                public void onEndOfSpeech() {
                    // The final transcript may still arrive after this signal.
                }
            });
            if (!running) {
                return;
            }
            sendState(reply, "正在聆听…");
            long deadline = SystemClock.elapsedRealtime() + 60000;
            while (running) {
                asr.feed(count == audio.length ? audio : Arrays.copyOf(audio, count));
                if (!running || SystemClock.elapsedRealtime() >= deadline) {
                    break;
                }
                count = readAudio(recorder, audio);
            }
            recorder.stop();
            if (!asr.isFinished()) {
                asr.finish();
                Thread.sleep(800);
            }
        } catch (Exception e) {
            if (running) {
                Log.w(TAG, "录音异常", e);
                sendState(reply, "录音异常：" + e.getMessage());
            }
        } finally {
            if (recorder != null) {
                try {
                    if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                        recorder.stop();
                    }
                } catch (RuntimeException e) {
                    Log.w(TAG, "停止麦克风失败", e);
                }
                try {
                    recorder.release();
                } catch (RuntimeException e) {
                    Log.w(TAG, "释放麦克风失败", e);
                }
            }
            synchronized (this) {
                running = false;
                client = null;
                asr.close();
                worker = null;
            }
            send(reply, MSG_SESSION_ENDED, null);
        }
    }

    private static int readAudio(AudioRecord recorder, byte[] audio) {
        int count = recorder.read(audio, 0, audio.length);
        if (count <= 0) {
            throw new IllegalStateException("无法读取麦克风，错误 " + count);
        }
        return count;
    }

    private static void deliver(Messenger reply, String text, boolean isFinal) {
        Bundle result = new Bundle();
        result.putString("text", text);
        result.putBoolean("final", isFinal);
        send(reply, MSG_TEXT, result);
    }

    private static void sendState(Messenger reply, String status) {
        Bundle result = new Bundle();
        result.putString("text", status);
        send(reply, MSG_STATE, result);
    }

    private static void send(Messenger reply, int what, Bundle result) {
        if (reply == null) {
            return;
        }
        try {
            Message msg = Message.obtain(null, what);
            if (result != null) {
                msg.setData(result);
            }
            reply.send(msg);
        } catch (RemoteException e) {
            Log.d(TAG, "Gboard 已离开语音会话", e);
        }
    }

    @Override
    public void onDestroy() {
        cancelSession();
        super.onDestroy();
    }
}
