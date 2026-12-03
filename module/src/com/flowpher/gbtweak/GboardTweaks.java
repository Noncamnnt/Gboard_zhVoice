package com.flowpher.gbtweak;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/* JADX INFO: loaded from: classes.dex */
public final class GboardTweaks implements IXposedHookLoadPackage {
    private static final String ACTION_STATUS = "com.flowpher.gbtweak.STATUS";
    private static final String ACTION_TOGGLE = "com.flowpher.gbtweak.TOGGLE";
    private static final String ACTION_VOICE_OFF = "com.flowpher.gbtweak.VOICE_OFF";
    private static final String ACTION_VOICE_ON = "com.flowpher.gbtweak.VOICE_ON";
    private static final String BRIDGE_PKG = "com.flowpher.gbtweak";
    private static final String BRIDGE_SVC = "com.flowpher.sogouvoice.SogouVoiceService";
    private static final String GB = "com.google.android.inputmethod.latin";
    private static final String ACCESS_POINTS_BAR = "com.google.android.libraries.inputmethod.accesspoint.widget.AccessPointsBar";
    private static final String ITEM_TRAD = "traditional_input";
    private static final String ITEM_VOICE = "sogou_voice";
    private static final String KEY_TRAD = "trad";
    private static final String KEY_VOICE = "voice";
    private static final int MSG_HELLO = 1;
    private static final int MSG_RECORD_START = 3;
    private static final int MSG_RECORD_STOP = 4;
    private static final int MSG_STATE = 5;
    private static final int MSG_SESSION_ENDED = 6;
    private static final int MSG_TEXT = 2;
    private static final String PREF = "gbtweak";
    // Gboard 18.6.3 access-point IDs and order preferences.
    private static final int RES_ACCESS_POINT_IDS = 0x7f0300d9;
    private static final int RES_ACCESS_POINTS_ORDER = 0x7f1408da;
    private static final int RES_FOLDABLE_ACCESS_POINTS_ORDER = 0x7f140970;
    private static final int RES_LABEL_TRAD = 2132020373;
    private static final int RES_LABEL_VOICE = 2132020388;
    private static final int RES_SC_TC = 2132019531;
    private static final String TAG = "GBTweak";
    private static volatile Context appCtx = null;
    private static volatile ServiceConnection bridgeConn = null;
    private static volatile Messenger bridgeMessenger = null;
    private static volatile InputConnection connection = null;
    private static volatile Object[] decoderArgs = null;
    private static volatile Object decoderProc = null;
    private static volatile Object imeSvc = null;
    private static volatile boolean itemInjected = false;
    private static volatile long lastCommitAt = 0;
    private static volatile String lastCommitted = null;
    private static volatile long lastPartialAt = 0;
    private static volatile boolean menuAtTop = true;
    private static boolean menuPositionPending;
    private static volatile Object overlayHost = null;
    private static volatile boolean ownFeed = false;
    private static volatile Object panelBox = null;
    private static volatile TextView panelText = null;
    private static volatile Object panelToolbar = null;
    private static final java.util.List<View> hiddenSiblings = new java.util.ArrayList<>();
    private static volatile View accessPointsPanel;
    private static volatile Object accessPointsManager;
    private static Runnable pendingToolbarStart;
    private static volatile boolean pendingRecord = false;
    private static volatile boolean receiverRegistered = false;
    private static volatile ClassLoader targetCl = null;
    private static volatile boolean trad = false;
    private static volatile boolean voice = false;
    private static volatile Object voiceController = null;
    private static volatile long voicePanelAt = 0;
    private static volatile boolean voiceSession = false;

    public static final class Control extends BroadcastReceiver {
        @Override // android.content.BroadcastReceiver
        public void onReceive(Context context, Intent intent) {
            String action = intent == null ? null : intent.getAction();
            if (action == null) {
                return;
            }
            GboardTweaks.log("broadcast: " + action);
            if (GboardTweaks.ACTION_TOGGLE.equals(action)) {
                GboardTweaks.toggleTraditional();
                return;
            }
            if (GboardTweaks.ACTION_VOICE_ON.equals(action)) {
                boolean unused = GboardTweaks.voice = true;
                GboardTweaks.saveState();
                GboardTweaks.syncAccessPoints();
                GboardTweaks.toast("语音劫持：开");
                return;
            }
            if (GboardTweaks.ACTION_VOICE_OFF.equals(action)) {
                boolean unused2 = GboardTweaks.voice = false;
                GboardTweaks.saveState();
                GboardTweaks.syncAccessPoints();
                GboardTweaks.toast("语音劫持：关");
                return;
            }
            if (!GboardTweaks.ACTION_STATUS.equals(action)) {
                if ("com.flowpher.gbtweak.MENU_TOP".equals(action)) {
                    GboardTweaks.requestMenuPosition(true);
                    return;
                }
                if ("com.flowpher.gbtweak.MENU_BOTTOM".equals(action)) {
                    GboardTweaks.requestMenuPosition(false);
                    return;
                }
                return;
            }
            StringBuilder sb = new StringBuilder("繁體=");
            sb.append(GboardTweaks.trad);
            sb.append(" 語音=");
            sb.append(GboardTweaks.voice);
            sb.append(" 菜單=");
            sb.append(GboardTweaks.itemInjected);
            sb.append(" 位置=");
            sb.append(GboardTweaks.menuAtTop ? "置顶" : "置底");
            GboardTweaks.toast(sb.toString());
            GboardTweaks.log("status: trad=" + GboardTweaks.trad + " voice=" + GboardTweaks.voice + " injected=" + GboardTweaks.itemInjected + " top=" + GboardTweaks.menuAtTop);
        }
    }

    private static void applyNativePref(final boolean z) {
        final Context context = appCtx;
        if (context == null) {
            log("applyNativePref: 还没有 Context");
        } else {
            new Handler(Looper.getMainLooper()).post(new Runnable() { // from class: com.flowpher.gbtweak.GboardTweaks.1
                @Override // java.lang.Runnable
                public void run() {
                    try {
                        XposedHelpers.callMethod(XposedHelpers.callStaticMethod(XposedHelpers.findClass("qpn", GboardTweaks.targetCl), "I", new Object[]{context}), "f", new Object[]{"enable_sc_tc_conversion", Boolean.valueOf(z)});
                        GboardTweaks.log("applyNativePref: enable_sc_tc_conversion=" + z);
                    } catch (Throwable th) {
                        GboardTweaks.log("applyNativePref 失败: " + th);
                    }
                }
            });
        }
    }

    private static boolean bindBridge() {
        Context context = appCtx;
        ServiceConnection serviceConnection = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder binder) {
                if (bridgeConn != this) {
                    return;
                }
                try {
                    Messenger messenger = new Messenger(binder);
                    Message hello = Message.obtain(null, MSG_HELLO);
                    hello.replyTo = clientMessenger(this);
                    messenger.send(hello);
                    messenger.send(Message.obtain(null, MSG_RECORD_START));
                    bridgeMessenger = messenger;
                    log("已连接按需语音服务并发送录音请求");
                } catch (Throwable t) {
                    log("发送录音请求失败: " + t);
                    finishVoiceSession();
                    toast("语音服务连接失败，请重试");
                }
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                if (bridgeConn == this) {
                    log("语音服务连接断开");
                    finishVoiceSession();
                }
            }

            @Override
            public void onBindingDied(ComponentName name) {
                onServiceDisconnected(name);
            }

            @Override
            public void onNullBinding(ComponentName name) {
                onServiceDisconnected(name);
            }
        };
        bridgeConn = serviceConnection;
        try {
            Intent intent = new Intent().setClassName(BRIDGE_PKG, BRIDGE_SVC);
            int flags = Context.BIND_AUTO_CREATE;
            if (Build.VERSION.SDK_INT >= 29) {
                flags |= Context.BIND_INCLUDE_CAPABILITIES;
            }
            boolean bound = context.bindService(intent, serviceConnection, flags);
            if (!bound) {
                bridgeConn = null;
            }
            return bound;
        } catch (Throwable t) {
            bridgeConn = null;
            log("绑定语音服务失败: " + t);
            return false;
        }
    }

    private static void finishVoiceSession() {
        pendingToolbarStart = null;
        pendingRecord = false;
        voiceSession = false;
        ServiceConnection bound = bridgeConn;
        bridgeConn = null;
        bridgeMessenger = null;
        if (bound != null) {
            try {
                appCtx.unbindService(bound);
                log("已解除语音服务绑定");
            } catch (IllegalArgumentException e) {
                log("语音服务绑定已解除: " + e);
            }
        }
        hidePanel();
    }

    private static View buildBarV2(Context ctx, float d) {
        int circle = (int) (40 * d);
        int pad = (int) (8 * d);

        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(16);
        bar.setBackgroundColor(-921102);           // 0xFFF1F3F4
        bar.setPadding(pad, 0, pad, 0);

        TextView back = circleButton(ctx, "\u2190", -14540254, -1, 20.0f);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                GboardTweaks.stopVoice();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(circle, circle));

        TextView tv = new TextView(ctx);
        tv.setTextColor(-14606047);                // 0xFF212121
        tv.setTextSize(18.0f);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(17);
        tv.setText("\u6b63\u5728\u542c\u53d6\u2026");
        bar.addView(tv, new LinearLayout.LayoutParams(0, -1, 1.0f));

        android.widget.ImageView collapse = new android.widget.ImageView(ctx);
        collapse.setImageDrawable(chevronIcon());
        collapse.setBackground(oval(-1));
        int cp = (int) (11 * d);
        collapse.setPadding(cp, cp, cp, cp);
        collapse.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                GboardTweaks.stopVoice();
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(circle, circle);
        clp.rightMargin = (int) (8 * d);
        bar.addView(collapse, clp);

        android.widget.ImageView mic = new android.widget.ImageView(ctx);
        mic.setImageDrawable(micIcon());
        mic.setBackground(oval(-9265987));         // 0xFFCEDFF9
        int mp = (int) (9 * d);
        mic.setPadding(mp, mp, mp, mp);
        mic.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                GboardTweaks.stopVoice();
            }
        });
        bar.addView(mic, new LinearLayout.LayoutParams(circle, circle));

        panelText = tv;
        return bar;
    }

    private static TextView circleButton(Context ctx, String text, int textColor,
                                         int bgColor, float size) {
        TextView v = new TextView(ctx);
        v.setText(text);
        v.setTextColor(textColor);
        v.setTextSize(size);
        v.setGravity(17);
        v.setBackground(oval(bgColor));
        return v;
    }

    private static GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    /** 手画双下箭头（收起），比字符 v 更像原生。 */
    private static android.graphics.drawable.Drawable chevronIcon() {
        return new android.graphics.drawable.Drawable() {
            private final android.graphics.Paint p =
                    new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

            @Override
            public void draw(android.graphics.Canvas c) {
                android.graphics.Rect b = getBounds();
                float w = b.width();
                float h = b.height();
                p.setColor(-14606047);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(w * 0.09f);
                p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                for (int i = 0; i < 2; i++) {
                    float y = h * (0.34f + 0.26f * i);
                    android.graphics.Path path = new android.graphics.Path();
                    path.moveTo(w * 0.22f, y - h * 0.09f);
                    path.lineTo(w * 0.50f, y + h * 0.09f);
                    path.lineTo(w * 0.78f, y - h * 0.09f);
                    c.drawPath(path, p);
                }
            }

            @Override
            public void setAlpha(int alpha) {
            }

            @Override
            public void setColorFilter(android.graphics.ColorFilter cf) {
            }

            @Override
            public int getOpacity() {
                return android.graphics.PixelFormat.TRANSLUCENT;
            }
        };
    }

    /** 手画麦克风（头 + 半圆底座 + 竖线）。 */
    private static android.graphics.drawable.Drawable micIcon() {
        return new android.graphics.drawable.Drawable() {
            private final android.graphics.Paint p =
                    new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

            @Override
            public void draw(android.graphics.Canvas c) {
                android.graphics.Rect b = getBounds();
                float w = b.width();
                float h = b.height();
                float cx = w / 2.0f;
                p.setColor(-14606047);
                p.setStyle(android.graphics.Paint.Style.FILL);
                android.graphics.RectF head = new android.graphics.RectF(
                        cx - w * 0.11f, h * 0.16f, cx + w * 0.11f, h * 0.55f);
                c.drawRoundRect(head, w * 0.11f, w * 0.11f, p);
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(w * 0.07f);
                android.graphics.RectF base = new android.graphics.RectF(
                        cx - w * 0.22f, h * 0.34f, cx + w * 0.22f, h * 0.72f);
                c.drawArc(base, 0.0f, 180.0f, false, p);
                c.drawLine(cx, h * 0.70f, cx, h * 0.86f, p);
            }

            @Override
            public void setAlpha(int alpha) {
            }

            @Override
            public void setColorFilter(android.graphics.ColorFilter cf) {
            }

            @Override
            public int getOpacity() {
                return android.graphics.PixelFormat.TRANSLUCENT;
            }
        };
    }

    private static Object buildItem(String id, int label, Runnable action) {
        Object builder = XposedHelpers.callStaticMethod(XposedHelpers.findClass("mmm", targetCl), "c");
        XposedHelpers.callMethod(builder, "l", id);
        XposedHelpers.setObjectField(builder, "c", shortcutIcon(id));
        XposedHelpers.callMethod(builder, "j", label);
        XposedHelpers.callMethod(builder, "q", action);
        if (ITEM_VOICE.equals(id)) {
            // The voice action closes the active grid itself before waiting for the toolbar.
            XposedHelpers.callMethod(builder, "c", "not_close_more_access_points", true);
        }
        return XposedHelpers.callMethod(builder, "a");
    }

    private static Icon shortcutIcon(String id) {
        android.util.DisplayMetrics metrics = appCtx.getResources().getDisplayMetrics();
        int size = Math.round(24 * metrics.density);
        Bitmap bitmap = Bitmap.createBitmap(metrics, size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        if (ITEM_VOICE.equals(id)) {
            Drawable mic = micIcon();
            mic.setBounds(0, 0, size, size);
            mic.draw(canvas);
        } else {
            String glyph = "繁";
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(size * 0.86f);
            paint.setColor(0xff212121);
            Rect bounds = new Rect();
            paint.getTextBounds(glyph, 0, glyph.length(), bounds);
            canvas.drawText(glyph, size / 2.0f - bounds.exactCenterX(),
                    size / 2.0f - bounds.exactCenterY(), paint);
        }
        return Icon.createWithBitmap(bitmap);
    }

    private static void startVoiceFromShortcut() {
        log("菜单点击: 语音");
        try {
            startBridge();
        } catch (Throwable t) {
            log("startBridge 失败: " + t);
            toast("搜狗语音启动失败");
        }
    }

    private static Messenger clientMessenger(ServiceConnection session) {
        return new Messenger(new Handler(Looper.getMainLooper()) {
            @Override
            public void handleMessage(Message message) {
                if (bridgeConn != session) {
                    return;
                }
                if (message.what == MSG_SESSION_ENDED) {
                    finishVoiceSession();
                } else if (message.what == MSG_STATE) {
                    String status = message.getData().getString("text");
                    log("桥接状态: " + status);
                    if (status != null && (status.startsWith("识别失败") || status.startsWith("录音异常")
                            || status.startsWith("无法打开麦克风") || status.startsWith("系统已静音"))) {
                        toast(status);
                    }
                } else if (message.what == MSG_TEXT) {
                    Bundle result = message.getData();
                    String text = result.getString("text");
                    if (result.getBoolean("final")) {
                        commitText(text);
                    } else if (voiceSession) {
                        showComposing(text);
                    }
                }
            }
        });
    }

    public static void commitText(String str) {
        if (str == null || str.length() == 0) {
            log("commit: 空文本，忽略");
            return;
        }
        long jCurrentTimeMillis = System.currentTimeMillis();
        if (str.equals(lastCommitted) && jCurrentTimeMillis - lastCommitAt < 3000) {
            log("commit: 重复结果，忽略");
            return;
        }
        pendingRecord = false;
        voiceSession = false;
        InputConnection inputConnectionCurrentConnection = currentConnection();
        if (inputConnectionCurrentConnection == null) {
            log("commit: 没有 InputConnection，文字未上屏");
            hidePanel();
            toast("没有输入框，文字未上屏");
            return;
        }
        try {
            inputConnectionCurrentConnection.finishComposingText();
        } catch (Throwable unused) {
        }
        hidePanel();
        try {
            inputConnectionCurrentConnection.commitText(str, 1);
            lastCommitted = str;
            lastCommitAt = jCurrentTimeMillis;
            log("commit: 已上屏 " + str.length() + " 字");
        } catch (Throwable th) {
            log("commit 失败: " + th);
        }
    }

    private static InputConnection currentConnection() {
        Object obj = imeSvc;
        InputConnection currentInputConnection = null;
        if (obj instanceof InputMethodService) {
            try {
                currentInputConnection = ((InputMethodService) obj).getCurrentInputConnection();
            } catch (Throwable unused) {
            }
        }
        return currentInputConnection != null ? currentInputConnection : connection;
    }

    private static void feedPanel(String str) {
        Object obj = voiceController;
        if (obj == null || str == null || str.isEmpty()) {
            return;
        }
        try {
            Object staticObjectField = XposedHelpers.getStaticObjectField(XposedHelpers.findClass("pmt", targetCl), "c");
            ownFeed = true;
            try {
                XposedHelpers.callMethod(obj, "h", new Object[]{str, staticObjectField, Boolean.TRUE});
            } finally {
                ownFeed = false;
            }
        } catch (Throwable th) {
            log("feedPanel 失败: " + th);
        }
    }

    private static void hidePanel() {
        new Handler(Looper.getMainLooper()).post(new Runnable() { // from class: com.flowpher.gbtweak.GboardTweaks.4
            @Override // java.lang.Runnable
            public void run() {
                try {
                    Object obj = GboardTweaks.panelBox;
                    if (obj instanceof View) {
                        View view = (View) obj;
                        Object obj2 = GboardTweaks.overlayHost;
                        if (obj2 instanceof WindowManager) {
                            try {
                                ((WindowManager) obj2).removeView(view);
                            } catch (Throwable unused) {
                            }
                        } else if (view.getParent() instanceof ViewGroup) {
                            ((ViewGroup) view.getParent()).removeView(view);
                        }
                    }
                } catch (Throwable th) {
                    GboardTweaks.log("hidePanel 失败: " + th);
                }
                Object unused2 = GboardTweaks.panelBox = null;
                TextView unused3 = GboardTweaks.panelText = null;
                Object unused4 = GboardTweaks.overlayHost = null;
                GboardTweaks.restorePanelHost();
            }
        });
    }

    private void hookBarContext(ClassLoader classLoader) {
        try {
            XposedBridge.hookAllConstructors(XposedHelpers.findClass(ACCESS_POINTS_BAR, classLoader), new XC_MethodHook() { // from class: com.flowpher.gbtweak.GboardTweaks.5
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                    try {
                        if (GboardTweaks.appCtx == null && methodHookParam.args != null && methodHookParam.args.length != 0 && (methodHookParam.args[0] instanceof Context)) {
                            Context unused2 = GboardTweaks.appCtx = (Context) methodHookParam.args[0];
                            GboardTweaks.loadState();
                            GboardTweaks.log("context captured, trad=" + GboardTweaks.trad + " voice=" + GboardTweaks.voice);
                        }
                        // 每次工具条重建都试一次注册（内部有 receiverRegistered 去重），
                        // 否则 appCtx 已被别处赋值时会漏注册，广播就永远收不到。
                        GboardTweaks.registerReceiver();
                    } catch (Throwable th) {
                        GboardTweaks.log("capture context 失败: " + th);
                    }
                }
            });
            log("hook AccessPointsBar.<init> ok");
        } catch (Throwable th) {
            log("hook AccessPointsBar.<init> 失败: " + th);
        }
    }

    private void hookAccessPoints(ClassLoader classLoader) {
        try {
            Class<?> managerClass = XposedHelpers.findClass("mpw", classLoader);
            Class<?> controllerClass = XposedHelpers.findClass("mpq", classLoader);
            Class<?> panelClass = XposedHelpers.findClass(
                    "com.google.android.libraries.inputmethod.accesspoint.widget.AccessPointsPanelV2", classLoader);

            // The native loader drops any saved IDs absent from this array.
            XposedBridge.hookAllMethods(Resources.class, "getStringArray", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (!Integer.valueOf(RES_ACCESS_POINT_IDS).equals(param.args[0])
                            || !(param.getResult() instanceof String[])
                            || !GB.equals(((Resources) param.thisObject).getResourcePackageName(RES_ACCESS_POINT_IDS))) {
                        return;
                    }
                    List<String> ids = new ArrayList<>(Arrays.asList((String[]) param.getResult()));
                    if (!ids.contains(ITEM_TRAD)) {
                        ids.add(ITEM_TRAD);
                    }
                    if (!ids.contains(ITEM_VOICE)) {
                        ids.add(ITEM_VOICE);
                    }
                    param.setResult(ids.toArray(new String[0]));
                }
            });

            XposedBridge.hookAllConstructors(managerClass, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.hasThrowable()) {
                        return;
                    }
                    accessPointsManager = param.thisObject;
                    if (appCtx == null) {
                        appCtx = (Context) XposedHelpers.callMethod(param.args[0], "getApplicationContext");
                        loadState();
                    }
                    syncAccessPoints();
                }
            });

            XposedBridge.hookAllMethods(panelClass, "l", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    accessPointsPanel = (View) param.thisObject;
                }
            });

            XposedBridge.hookAllMethods(controllerClass, "F", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    applyMenuPosition(param.thisObject);
                }
            });
            log("hook Gboard 原生快捷入口和排序");
        } catch (Throwable t) {
            log("hook AccessPoints 失败: " + t);
        }
    }

    private static void syncAccessPoints() {
        Object manager = accessPointsManager;
        if (manager == null) {
            return;
        }
        try {
            Object controller = XposedHelpers.getObjectField(manager, "r");
            Object registry = XposedHelpers.getObjectField(controller, "h");
            if (!Boolean.TRUE.equals(XposedHelpers.callMethod(registry, "containsKey", ITEM_TRAD))) {
                Object item = buildItem(ITEM_TRAD, RES_LABEL_TRAD, GboardTweaks::toggleTraditional);
                XposedHelpers.callMethod(controller, "g", item, false);
                log("已注册快捷入口: " + ITEM_TRAD);
            }
            boolean voiceRegistered = Boolean.TRUE.equals(XposedHelpers.callMethod(registry, "containsKey", ITEM_VOICE));
            if (voice && !voiceRegistered) {
                Object item = buildItem(ITEM_VOICE, RES_LABEL_VOICE, GboardTweaks::startVoiceFromShortcut);
                XposedHelpers.callMethod(controller, "g", item, false);
                log("已注册快捷入口: " + ITEM_VOICE);
            } else if (!voice && voiceRegistered) {
                // Remove the item model. The native order retains its ID for the next enable.
                XposedHelpers.callMethod(controller, "c", ITEM_VOICE);
            }
            itemInjected = true;
        } catch (Throwable t) {
            log("注册快捷入口失败: " + t);
        }
    }

    private static void requestMenuPosition(boolean atTop) {
        menuAtTop = atTop;
        menuPositionPending = true;
        saveState();
        Object manager = accessPointsManager;
        if (manager != null) {
            applyMenuPosition(XposedHelpers.getObjectField(manager, "r"));
        }
        toast(atTop ? "菜单项：置顶" : "菜单项：置底");
    }

    private static void applyMenuPosition(Object controller) {
        try {
            Object bar = XposedHelpers.getObjectField(controller, "j");
            if (bar == null) {
                return;
            }
            Object order = XposedHelpers.getObjectField(controller, "g");
            Object prefs = XposedHelpers.getObjectField(order, "h");
            boolean foldable = "DEVICE_FOLDABLE".equals(String.valueOf(XposedHelpers.getObjectField(order, "g")));
            String saved = (String) XposedHelpers.callMethod(prefs, "o",
                    foldable ? RES_FOLDABLE_ACCESS_POINTS_ORDER : RES_ACCESS_POINTS_ORDER, "");
            List<String> savedIds = Arrays.asList(saved.split(";"));
            Object registry = XposedHelpers.getObjectField(controller, "h");
            boolean moveTrad = (menuPositionPending || !savedIds.contains(ITEM_TRAD))
                    && Boolean.TRUE.equals(XposedHelpers.callMethod(registry, "containsKey", ITEM_TRAD));
            boolean moveVoice = (menuPositionPending || !savedIds.contains(ITEM_VOICE))
                    && Boolean.TRUE.equals(XposedHelpers.callMethod(registry, "containsKey", ITEM_VOICE));
            if (moveTrad || moveVoice) {
                List<?> visibleItems = (List<?>) XposedHelpers.callMethod(controller, "w");
                int pinned = (Integer) XposedHelpers.callMethod(bar, "c");
                int index = menuAtTop ? 0 : Math.max(0, visibleItems.size() - pinned);
                if (menuAtTop && moveVoice) {
                    XposedHelpers.callMethod(controller, "x", ITEM_VOICE, index, true);
                }
                if (moveTrad) {
                    XposedHelpers.callMethod(controller, "x", ITEM_TRAD, index, true);
                }
                if (!menuAtTop && moveVoice) {
                    XposedHelpers.callMethod(controller, "x", ITEM_VOICE, index, true);
                }
                XposedHelpers.callMethod(controller, "G");
            }
            menuPositionPending = false;
        } catch (Throwable t) {
            log("保存快捷入口默认位置失败: " + t);
        }
    }

    private void hookConnectionCapture(ClassLoader classLoader) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass("owy", classLoader), "f", new XC_MethodHook() { // from class: com.flowpher.gbtweak.GboardTweaks.6
                protected void beforeHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                    if (methodHookParam.args == null || methodHookParam.args.length < 1 || !(methodHookParam.args[0] instanceof InputConnection)) {
                        return;
                    }
                    InputConnection unused = GboardTweaks.connection = (InputConnection) methodHookParam.args[0];
                    if (!GboardTweaks.voiceSession || GboardTweaks.ownFeed) {
                        return;
                    }
                    methodHookParam.setResult((Object) null);
                }
            });
            log("hook owy.f (capture InputConnection) ok");
        } catch (Throwable th) {
            log("hook owy.f 失败: " + th);
        }
    }

    private void hookDecoderFlag(ClassLoader classLoader) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass("com.google.android.apps.inputmethod.libs.chinese.ime.hmm.AbstractHmmChineseDecodeProcessor", classLoader), "a", new XC_MethodHook() { // from class: com.flowpher.gbtweak.GboardTweaks.7
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                    if (GboardTweaks.trad && (methodHookParam.method instanceof Method)) {
                        Method method = (Method) methodHookParam.method;
                        if (method.getParameterTypes().length == 0 && method.getReturnType() == Boolean.TYPE) {
                            methodHookParam.setResult(Boolean.TRUE);
                        }
                    }
                }
            });
            log("hook decoder.a ok");
        } catch (Throwable th) {
            log("hook decoder.a 失败: " + th);
        }
    }

    private void hookDecoderInit(ClassLoader classLoader) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass("com.google.android.apps.inputmethod.libs.chinese.ime.hmm.AbstractHmmChineseDecodeProcessor", classLoader), "af", new XC_MethodHook() { // from class: com.flowpher.gbtweak.GboardTweaks.8
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                    if (methodHookParam.args == null || methodHookParam.args.length != 3) {
                        return;
                    }
                    Object unused = GboardTweaks.decoderProc = methodHookParam.thisObject;
                    Object[] unused2 = GboardTweaks.decoderArgs = (Object[]) methodHookParam.args.clone();
                    GboardTweaks.log("记住解码器初始化参数 (" + methodHookParam.args[0].getClass().getSimpleName() + ")");
                }
            });
            log("hook decoder.af ok");
        } catch (Throwable th) {
            log("hook decoder.af 失败: " + th);
        }
    }

    private void hookImeService(ClassLoader classLoader) {
        try {
            Class<?> imeClass = XposedHelpers.findClass("pbk", classLoader);
            XposedBridge.hookAllConstructors(imeClass, new XC_MethodHook() { // from class: com.flowpher.gbtweak.GboardTweaks.11
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                    if (GboardTweaks.imeSvc != null || methodHookParam.thisObject == null) {
                        return;
                    }
                    Object unused = GboardTweaks.imeSvc = methodHookParam.thisObject;
                    GboardTweaks.log("抓到 IME 服务实例: " + methodHookParam.thisObject.getClass().getName());
                }
            });
            XposedBridge.hookAllMethods(imeClass, "onWindowHidden", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (bridgeConn != null || pendingToolbarStart != null) {
                        finishVoiceSession();
                    }
                }
            });
            log("hook pbk.<init> ok");
        } catch (Throwable th) {
            log("hook pbk 失败: " + th);
        }
    }

    private void hookMicKey(ClassLoader classLoader) {
        hookVoiceEvent(classLoader);
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass("kla", classLoader), "g", new XC_MethodHook() { // from class: com.flowpher.gbtweak.GboardTweaks.13
                protected void beforeHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                    try {
                        if (GboardTweaks.voice && methodHookParam.args != null
                                && methodHookParam.args.length == 2 && methodHookParam.args[0] instanceof String) {
                            GboardTweaks.startBridge();
                            methodHookParam.setResult(null);
                            GboardTweaks.log("麦克风键(kla.g) -> 搜狗语音");
                        }
                    } catch (Throwable th) {
                        GboardTweaks.log("劫持麦克风键失败: " + th);
                    }
                }
            });
            log("hook kla.g ok");
        } catch (Throwable th) {
            log("hook kla.g 失败: " + th);
        }
    }

    private void hookPrefRead(ClassLoader classLoader) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass("cei", classLoader), "x", new XC_MethodHook() { // from class: com.flowpher.gbtweak.GboardTweaks.14
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                    if (GboardTweaks.trad && methodHookParam.args != null && methodHookParam.args.length == 2) {
                        Object obj = methodHookParam.args[0];
                        if ((obj instanceof Integer) && ((Integer) obj).intValue() == GboardTweaks.RES_SC_TC) {
                            methodHookParam.setResult(Boolean.TRUE);
                        }
                    }
                }
            });
            log("hook cei.x ok");
        } catch (Throwable th) {
            log("hook cei.x 失败: " + th);
        }
    }

    private void hookVoiceEvent(ClassLoader classLoader) {
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass("kng", classLoader), "m", new XC_MethodHook() { // from class: com.flowpher.gbtweak.GboardTweaks.15
                protected void beforeHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                    try {
                        if (methodHookParam.args == null || methodHookParam.args.length != 1) {
                            return;
                        }
                        int intField = XposedHelpers.getIntField(XposedHelpers.callMethod(methodHookParam.args[0], "g", new Object[0]), "c");
                        if (intField == -10042 && GboardTweaks.voice) {
                            GboardTweaks.startBridge();
                            methodHookParam.setResult(Boolean.TRUE);
                            GboardTweaks.log("LAUNCH_VOICE_IME -> 搜狗语音");
                        }
                    } catch (Throwable th) {
                        GboardTweaks.log("语音事件 hook 异常: " + th);
                    }
                }
            });
            log("hook kng.m(VoiceImeExtension.consumeEvent) ok");
        } catch (Throwable th) {
            log("hook kng.m 失败: " + th);
        }
    }

    private void hookVoicePanel(ClassLoader classLoader) {
        try {
            XposedBridge.hookAllConstructors(XposedHelpers.findClass("khu", classLoader), new XC_MethodHook() { // from class: com.flowpher.gbtweak.GboardTweaks.28
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                    try {
                        if (methodHookParam.args == null || methodHookParam.args.length < 2 || methodHookParam.args[1] == null) {
                            return;
                        }
                        Object unused = GboardTweaks.voiceController = methodHookParam.args[1];
                        long unused2 = GboardTweaks.voicePanelAt = System.currentTimeMillis();
                        GboardTweaks.log("抓到 Gboard 语音控制器 khn: " + methodHookParam.args[1].getClass().getName());
                        if (!GboardTweaks.voice || GboardTweaks.voiceSession) {
                            return;
                        }
                        GboardTweaks.log("面板已创建 → 自动开始搜狗语音");
                        new Handler(Looper.getMainLooper()).post(new Runnable() { // from class: com.flowpher.gbtweak.GboardTweaks.28.1
                            @Override // java.lang.Runnable
                            public void run() {
                                GboardTweaks.startBridge();
                            }
                        });
                    } catch (Throwable th) {
                        GboardTweaks.log("抓 khn 失败: " + th);
                    }
                }
            });
            log("hook khu.<init> ok");
        } catch (Throwable th) {
            log("hook khu 失败: " + th);
        }
        try {
            XposedBridge.hookAllMethods(XposedHelpers.findClass("khn", classLoader), "h", new XC_MethodHook() { // from class: com.flowpher.gbtweak.GboardTweaks.29
                protected void beforeHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                    if (GboardTweaks.ownFeed || !GboardTweaks.voiceSession) {
                        return;
                    }
                    methodHookParam.setResult((Object) null);
                }
            });
            log("hook khn.h ok");
        } catch (Throwable th2) {
            log("hook khn.h 失败: " + th2);
        }
    }

    public static int keyboardHeight(InputMethodService inputMethodService) {
        int height;
        try {
            Window window = inputMethodService.getWindow() == null ? null : inputMethodService.getWindow().getWindow();
            if (window != null && window.getDecorView() != null && (height = window.getDecorView().getHeight()) > 0) {
                return height;
            }
        } catch (Throwable unused) {
        }
        return (int) (inputMethodService.getResources().getDisplayMetrics().density * 300.0f);
    }

    public static void loadState() {
        Context context = appCtx;
        if (context == null) {
            return;
        }
        try {
            SharedPreferences sharedPreferences = context.getSharedPreferences(PREF, 0);
            trad = sharedPreferences.getBoolean(KEY_TRAD, false);
            voice = sharedPreferences.getBoolean(KEY_VOICE, false);
            menuAtTop = sharedPreferences.getBoolean("menu_top", true);
        } catch (Throwable th) {
            log("读状态失败: " + th);
        }
    }

    public static void log(String str) {
        XposedBridge.log(TAG + ": " + str);
    }

    public static void registerReceiver() {
        Context context;
        if (receiverRegistered || (context = appCtx) == null) {
            return;
        }
        try {
            IntentFilter intentFilter = new IntentFilter();
            intentFilter.addAction(ACTION_TOGGLE);
            intentFilter.addAction(ACTION_VOICE_ON);
            intentFilter.addAction(ACTION_VOICE_OFF);
            intentFilter.addAction(ACTION_STATUS);
            intentFilter.addAction("com.flowpher.gbtweak.MENU_TOP");
            intentFilter.addAction("com.flowpher.gbtweak.MENU_BOTTOM");
            if (Build.VERSION.SDK_INT >= 33) {
                // RECEIVER_EXPORTED(2)：这样 adb shell 发的调试广播也能收到
                context.registerReceiver(new Control(), intentFilter, 2);
            } else {
                context.registerReceiver(new Control(), intentFilter);
            }
            receiverRegistered = true;
            log("control receiver registered");
        } catch (Throwable th) {
            log("注册广播失败: " + th);
        }
    }

    private static void reinitDecoder() {
        final Object obj = decoderProc;
        final Object[] objArr = decoderArgs;
        if (obj == null || objArr == null) {
            log("reinitDecoder: 还没记录到初始化参数，下次弹键盘才生效");
        } else {
            new Handler(Looper.getMainLooper()).post(new Runnable() { // from class: com.flowpher.gbtweak.GboardTweaks.20
                @Override // java.lang.Runnable
                public void run() {
                    try {
                        XposedHelpers.callMethod(obj, "af", objArr);
                        GboardTweaks.log("reinitDecoder: 已重建解码参数");
                    } catch (Throwable th) {
                        GboardTweaks.log("reinitDecoder 失败: " + th);
                    }
                }
            });
        }
    }

    private static boolean isVisible(View view) {
        return view != null && view.isAttachedToWindow() && view.isShown();
    }

    private static boolean closeAccessPanel(View panel) {
        Object manager = accessPointsManager;
        if (manager == null) {
            log("语音入口: 未找到 Gboard 菜单控制器");
            return false;
        }
        try {
            Object controller = XposedHelpers.getObjectField(manager, "r");
            if (XposedHelpers.getObjectField(controller, "v") != panel) {
                log("语音入口: Gboard 菜单控制器与当前面板不匹配");
                return false;
            }

            // Gboard 18.6.3: CLOSE_MORE_ACCESS_POINTS 由 mpw.y(true, true) 处理。
            XposedHelpers.callMethod(manager, "y", true, true);
            log("语音入口: 已请求 Gboard 原生收起菜单");
            return true;
        } catch (Throwable t) {
            log("语音入口: 原生收起菜单失败: " + t);
            return false;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public static void restorePanelHost() {
        try {
            Object obj = panelToolbar;
            if (obj instanceof View) {
                ((View) obj).setVisibility(0);
                log("restorePanelHost: 工具条已恢复");
            }
            for (View v : hiddenSiblings) {
                v.setVisibility(0);
            }
            hiddenSiblings.clear();
        } catch (Throwable th) {
            log("restorePanelHost 失败: " + th);
        }
        panelToolbar = null;
    }

    public static void saveState() {
        Context context = appCtx;
        if (context == null) {
            return;
        }
        try {
            context.getSharedPreferences(PREF, 0).edit().putBoolean(KEY_TRAD, trad).putBoolean(KEY_VOICE, voice).putBoolean("menu_top", menuAtTop).apply();
        } catch (Throwable th) {
            log("写状态失败: " + th);
        }
    }

    // The grid and the ordinary keyboard can each inflate a bar. Select the current window's row.
    private static View findToolbarInWindow(View root) {
        if (!(root instanceof ViewGroup) || !isVisible(root)) {
            return null;
        }
        ViewGroup parent = (ViewGroup) root;
        for (int index = 0; index < parent.getChildCount(); index++) {
            View child = parent.getChildAt(index);
            if (ACCESS_POINTS_BAR.equals(child.getClass().getName())) {
                // Candidate suggestions can hide the bar while its row stays visible.
                if (parent.isLaidOut() && parent.getWidth() > 0 && parent.getHeight() > 0) {
                    return child;
                }
            } else {
                View toolbar = findToolbarInWindow(child);
                if (toolbar != null) {
                    return toolbar;
                }
            }
        }
        return null;
    }

    private static boolean showBarInWindow(boolean allowDecorFallback) {
        try {
            Object obj = imeSvc;
            if (!(obj instanceof InputMethodService)) {
                return false;
            }
            InputMethodService inputMethodService = (InputMethodService) obj;
            Window window = inputMethodService.getWindow() == null ? null : inputMethodService.getWindow().getWindow();
            if (window == null) {
                return false;
            }
            View decorView = window.getDecorView();
            if (!(decorView instanceof ViewGroup)) {
                return false;
            }
            ViewGroup viewGroup = (ViewGroup) decorView;
            final View toolbar = findToolbarInWindow(viewGroup);
            if (toolbar == null && !allowDecorFallback) {
                return false;
            }
            float f = inputMethodService.getResources().getDisplayMetrics().density;
            View viewBuildBar = buildBarV2(inputMethodService, f);
            if (toolbar == null) {
                FrameLayout.LayoutParams layoutParams = new FrameLayout.LayoutParams(-1, (int) (f * 48.0f));
                layoutParams.gravity = 48;
                viewGroup.addView(viewBuildBar, layoutParams);
                panelBox = viewBuildBar;
                log("showBarInWindow: 没拿到工具条，贴窗口顶部");
                return true;
            }
            final ViewGroup barParent = (ViewGroup) toolbar.getParent();
            final boolean toolbarVisible = toolbar.getVisibility() == View.VISIBLE;
            final int height = toolbarVisible && toolbar.getHeight() > 0 ? toolbar.getHeight() : barParent.getHeight();

            // 关键：加在「工具条自己的父容器」里，用 parent 相对坐标 toolbar.getTop()，
            // 而不是窗口坐标 —— 窗口坐标在不同 App（adjustResize / 全屏）下会差一整屏。
            if (barParent instanceof FrameLayout) {
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, height);
                lp.gravity = 48;
                lp.topMargin = toolbarVisible ? Math.max(0, toolbar.getTop()) : 0;
                barParent.addView(viewBuildBar, lp);
            } else {
                barParent.addView(viewBuildBar, new ViewGroup.LayoutParams(-1, height));
            }

            viewBuildBar.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        int top = toolbarVisible ? Math.max(0, toolbar.getTop()) : 0;
                        if (barParent instanceof FrameLayout) {
                            FrameLayout.LayoutParams p2 =
                                    new FrameLayout.LayoutParams(-1, toolbarVisible && toolbar.getHeight() > 0
                                            ? toolbar.getHeight() : height);
                            p2.gravity = 48;
                            p2.topMargin = top;
                            viewBuildBar.setLayoutParams(p2);
                        }
                        log("reposition: parentTop=" + top + " toolbarH=" + toolbar.getHeight()
                                + " parentH=" + barParent.getHeight()
                                + " parent=" + barParent.getClass().getSimpleName());
                    } catch (Throwable th) {
                        log("reposition 失败: " + th);
                    }
                }
            });
            panelToolbar = toolbarVisible ? toolbar : null;
            panelBox = viewBuildBar;
            // 用 INVISIBLE 而不是 GONE：保留这一行的高度，我们的条正好盖住它
            if (toolbarVisible) {
                toolbar.setVisibility(View.INVISIBLE);
            }
            // 同一行两侧还有 Gboard 自己的按钮（九宫格/麦克风），一起藏掉才像原生的整条
            try {
                if (barParent.getParent() instanceof ViewGroup) {
                    ViewGroup gp = (ViewGroup) barParent.getParent();
                    hiddenSiblings.clear();
                    for (int i = 0; i < gp.getChildCount(); i++) {
                        View c = gp.getChildAt(i);
                        if (c != barParent && c.getVisibility() == 0) {
                            c.setVisibility(4);
                            hiddenSiblings.add(c);
                        }
                    }
                    log("showBarInWindow: 同时隐藏了 " + hiddenSiblings.size() + " 个同行按钮");
                }
            } catch (Throwable ignored) {
            }
            log("showBarInWindow: 已插入工具条父容器 (parent="
                    + barParent.getClass().getSimpleName() + " top=" + toolbar.getTop()
                    + " h=" + height + ")");
            return true;
        } catch (Throwable th) {
            log("showBarInWindow 失败: " + th);
            return false;
        }
    }

    public static void showComposing(String str) {
        if (str == null || str.length() == 0) {
            return;
        }
        lastPartialAt = System.currentTimeMillis();
        if (voiceController != null) {
            feedPanel(str);
        } else {
            updatePanel(str);
        }
    }

    private static void showPanel() {
        new Handler(Looper.getMainLooper()).post(new Runnable() { // from class: com.flowpher.gbtweak.GboardTweaks.21
            @Override // java.lang.Runnable
            public void run() {
                try {
                    if (GboardTweaks.voiceController != null && System.currentTimeMillis() - GboardTweaks.voicePanelAt < 8000) {
                        GboardTweaks.log("showPanel: 用 Gboard 自带面板，跳过自绘字幕条");
                        return;
                    }
                    if (!GboardTweaks.showBarInWindow(true) && GboardTweaks.panelBox == null) {
                        Object obj = GboardTweaks.imeSvc;
                        if (!(obj instanceof InputMethodService)) {
                            GboardTweaks.log("showPanel: 没有 IME 窗口，跳过");
                            return;
                        }
                        InputMethodService inputMethodService = (InputMethodService) obj;
                        float f = inputMethodService.getResources().getDisplayMetrics().density;
                        GradientDrawable gradientDrawable = new GradientDrawable();
                        gradientDrawable.setColor(-266329820);
                        gradientDrawable.setCornerRadius(22.0f * f);
                        LinearLayout linearLayout = new LinearLayout(inputMethodService);
                        linearLayout.setOrientation(0);
                        linearLayout.setBackground(gradientDrawable);
                        linearLayout.setGravity(16);
                        int i = (int) (10.0f * f);
                        float f2 = 8.0f * f;
                        int i2 = (int) f2;
                        linearLayout.setPadding((int) (16.0f * f), i, i2, i);
                        linearLayout.setElevation(f2);
                        TextView textView = new TextView(inputMethodService);
                        textView.setText("🎤");
                        textView.setTextSize(18.0f);
                        linearLayout.addView(textView);
                        TextView textView2 = new TextView(inputMethodService);
                        textView2.setTextColor(-1);
                        textView2.setTextSize(15.0f);
                        textView2.setSingleLine(true);
                        textView2.setEllipsize(TextUtils.TruncateAt.END);
                        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(0, -2, 1.0f);
                        layoutParams.leftMargin = i2;
                        textView2.setText("正在听…");
                        linearLayout.addView(textView2, layoutParams);
                        TextView textView3 = new TextView(inputMethodService);
                        textView3.setText("停止");
                        textView3.setTextColor(-7686920);
                        textView3.setTextSize(15.0f);
                        int i3 = (int) (12.0f * f);
                        int i4 = (int) (f * 6.0f);
                        textView3.setPadding(i3, i4, i3, i4);
                        textView3.setOnClickListener(new View.OnClickListener() { // from class: com.flowpher.gbtweak.GboardTweaks.21.1
                            @Override // android.view.View.OnClickListener
                            public void onClick(View view) {
                                GboardTweaks.stopVoice();
                            }
                        });
                        linearLayout.addView(textView3);
                        Object unused = GboardTweaks.panelBox = linearLayout;
                        TextView unused2 = GboardTweaks.panelText = textView2;
                        if (Settings.canDrawOverlays(inputMethodService)) {
                            WindowManager windowManager = (WindowManager) inputMethodService.getSystemService("window");
                            WindowManager.LayoutParams layoutParams2 = new WindowManager.LayoutParams(-1, -2, 2038, 40, -3);
                            layoutParams2.gravity = 80;
                            layoutParams2.x = i3;
                            layoutParams2.width = -1;
                            layoutParams2.y = GboardTweaks.keyboardHeight(inputMethodService) + i2;
                            windowManager.addView(linearLayout, layoutParams2);
                            Object unused3 = GboardTweaks.overlayHost = windowManager;
                            GboardTweaks.log("showPanel: 已用悬浮窗显示（键盘上方）");
                            return;
                        }
                        Window window = inputMethodService.getWindow() == null ? null : inputMethodService.getWindow().getWindow();
                        if (window == null) {
                            Object unused4 = GboardTweaks.panelBox = null;
                            TextView unused5 = GboardTweaks.panelText = null;
                            return;
                        }
                        View decorView = window.getDecorView();
                        if (!(decorView instanceof ViewGroup)) {
                            Object unused6 = GboardTweaks.panelBox = null;
                            TextView unused7 = GboardTweaks.panelText = null;
                            return;
                        }
                        FrameLayout.LayoutParams layoutParams3 = new FrameLayout.LayoutParams(-1, -2);
                        layoutParams3.gravity = 48;
                        layoutParams3.leftMargin = i2;
                        layoutParams3.rightMargin = i2;
                        layoutParams3.topMargin = i4;
                        ((ViewGroup) decorView).addView(linearLayout, layoutParams3);
                        GboardTweaks.log("showPanel: 无悬浮窗权限，贴在键盘顶部（建议去 App 里授权）");
                    }
                } catch (Throwable th) {
                    GboardTweaks.log("showPanel 失败: " + th);
                }
            }
        });
    }

    public static void startBridge() {
        Handler main = new Handler(Looper.getMainLooper());
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(GboardTweaks::startBridge);
            return;
        }
        if (appCtx == null || voiceSession || pendingToolbarStart != null || bridgeConn != null) {
            return;
        }

        View panel = accessPointsPanel;
        if (isVisible(panel)) {
            if (closeAccessPanel(panel)) {
                waitForVoiceToolbar(main);
            } else {
                toast("无法收起 Gboard 菜单，请关闭菜单后重试");
            }
            return;
        }

        Object service = imeSvc;
        if (service instanceof InputMethodService && !((InputMethodService) service).isInputViewShown()) {
            ((InputMethodService) service).requestShowSelf(0);
            waitForVoiceToolbar(main);
            return;
        }
        showPanel();
        beginVoiceSession();
    }

    private static void waitForVoiceToolbar(Handler main) {
        long deadline = SystemClock.uptimeMillis() + 2000;
        pendingToolbarStart = new Runnable() {
            @Override
            public void run() {
                if (pendingToolbarStart != this) {
                    return;
                }
                Object service = imeSvc;
                if (service instanceof InputMethodService && ((InputMethodService) service).isInputViewShown()
                        && !isVisible(accessPointsPanel) && showBarInWindow(false)) {
                    pendingToolbarStart = null;
                    log("语音入口: 普通键盘工具条就绪");
                    beginVoiceSession();
                    return;
                }
                if (SystemClock.uptimeMillis() >= deadline) {
                    pendingToolbarStart = null;
                    log("语音入口: 等待普通键盘工具条超时");
                    toast("键盘未就绪，请重试");
                    return;
                }
                main.postDelayed(this, 32);
            }
        };
        main.post(pendingToolbarStart);
    }

    private static void beginVoiceSession() {
        pendingRecord = true;
        voiceSession = true;
        lastPartialAt = System.currentTimeMillis();
        if (!bindBridge()) {
            finishVoiceSession();
            toast("请先打开 Gboard 增强，点一次测试输入框后重试");
            return;
        }
        Handler main = new Handler(Looper.getMainLooper());
        ServiceConnection session = bridgeConn;
        main.postDelayed(() -> {
            if (bridgeConn == session && bridgeMessenger == null) {
                finishVoiceSession();
                toast("语音服务连接超时，请重试");
            }
        }, 3000);
        main.postDelayed(() -> {
            if (bridgeConn == session && pendingRecord && System.currentTimeMillis() - lastPartialAt >= 15000) {
                log("15 秒没有识别结果，自动停止");
                stopVoice();
            }
        }, 16000);
    }

    public static void stopVoice() {
        pendingToolbarStart = null;
        pendingRecord = false;
        voiceSession = false;
        hidePanel();
        ServiceConnection session = bridgeConn;
        Messenger messenger = bridgeMessenger;
        if (messenger == null) {
            finishVoiceSession();
        } else {
            try {
                messenger.send(Message.obtain(null, MSG_RECORD_STOP));
                log("已发送停止录音请求");
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (bridgeConn == session) {
                        finishVoiceSession();
                    }
                }, 2500);
            } catch (Throwable t) {
                log("发送停止录音请求失败: " + t);
                finishVoiceSession();
            }
        }
        toast("已停止");
    }

    public static void toast(final String str) {
        new Handler(Looper.getMainLooper()).post(new Runnable() { // from class: com.flowpher.gbtweak.GboardTweaks.24
            @Override // java.lang.Runnable
            public void run() {
                Context context = GboardTweaks.appCtx;
                if (context != null) {
                    Toast.makeText(context, str, 0).show();
                }
            }
        });
    }

    public static void toggleTraditional() {
        trad = !trad;
        saveState();
        applyNativePref(trad);
        toast(trad ? "繁體輸入：開" : "簡體輸入：開");
        log("trad = " + trad + " (已写入 Gboard 原生开关)");
        reinitDecoder();
    }

    private static void updatePanel(final String str) {
        new Handler(Looper.getMainLooper()).post(new Runnable() { // from class: com.flowpher.gbtweak.GboardTweaks.25
            @Override // java.lang.Runnable
            public void run() {
                TextView textView = GboardTweaks.panelText;
                if (textView != null) {
                    textView.setText(str);
                }
            }
        });
    }

    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam loadPackageParam) {
        if (GB.equals(loadPackageParam.packageName)) {
            try {
                log("loaded into " + loadPackageParam.packageName + " (" + loadPackageParam.processName + ")");
                targetCl = loadPackageParam.classLoader;
                hookPrefRead(loadPackageParam.classLoader);
                hookDecoderFlag(loadPackageParam.classLoader);
                hookDecoderInit(loadPackageParam.classLoader);
                hookImeService(loadPackageParam.classLoader);
                hookConnectionCapture(loadPackageParam.classLoader);
                hookBarContext(loadPackageParam.classLoader);
                hookAccessPoints(loadPackageParam.classLoader);
                hookVoicePanel(loadPackageParam.classLoader);
                hookMicKey(loadPackageParam.classLoader);
            } catch (Throwable th) {
                log("handleLoadPackage 异常: " + th);
            }
        }
    }
}
