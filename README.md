# Gboard_zhVoice

一个第三方 LSPosed 模块，为 Gboard 添加搜狗语音输入，并在工具栏菜单中提供繁简中文快捷切换按钮。

- **搜狗语音输入** · 点击「语音输入」后开始识别，识别结果会输入当前编辑框。语音默认按需启动，结束后自动断开服务。
- **繁简中文切换** · 点击「繁体中文」可切换简体与繁体输入。两个按钮都可在 Gboard 的工具栏编辑界面拖放，位置由 Gboard 保存。

## 下载

[下载 Gboard_zhVoice-v2.8.1.apk](https://github.com/Noncamnnt/Gboard_zhVoice/releases/download/v2.8.1/Gboard_zhVoice-v2.8.1.apk)

模块包名为 `com.noncamnnt.gbtweak`。从早期包名迁移时，Android 会将它视为新应用，请先在 LSPosed 停用旧模块，再启用新版并重新授予录音权限。

## 维护说明

本仓库按现状分享，作者没有后续维护或更新计划。遇到 Bug、功能失效，或想适配新版 Gboard，欢迎直接 Fork，自行修改和维护。

## 安装与使用

已在 Android 16 上验证 Gboard 18.6.3（18.6.3.1002251336-release-arm64-v8a）。模块使用该版本的 Gboard 内部接口，其他版本需要适配。

1. 安装模块 APK，在 LSPosed 启用模块，确认推荐作用域 Gboard（`com.google.android.inputmethod.latin`）已勾选，然后重启 Gboard 进程。
2. 打开「Gboard 增强」，授予录音权限，在测试输入框里弹出一次 Gboard。每次更新模块后也执行一次这步。
3. 键盘弹出后，通过 ADB 启用搜狗语音。随后即可在 Gboard 的九宫格菜单中选择「语音输入」或「繁体中文」。

```sh
adb shell am broadcast -a com.noncamnnt.gbtweak.VOICE_ON -p com.google.android.inputmethod.latin
```

语音输入会把会话中的录音发送到搜狗语音识别服务。

## 语音模式

- **按需（默认）** · 点击 Gboard 的语音入口时，键盘连接录音服务。录音结束后解除连接，语音服务退出，空闲进程由 Android 管理。
- **常驻（可选）** · 在模块设置中点「开启语音常驻（可选）」，语音服务会带着通知在后台待命。按需模式遇到麦克风权限或连接问题时，可以用这个模式。点「切换到按需录音」会停止常驻，下次点语音时再按需连接。

两种模式使用同一个搜狗识别流程，都是在触发语音输入后才开始录音。

## 构建

需要 Python 3、JDK 21、Android SDK Platform 35 和 Build-Tools 35.0.0。设置环境变量 `JAVA_HOME` 和 `ANDROID_SDK_ROOT`（或 `ANDROID_HOME`），再运行下面的命令。

```sh
python tools/build_module.py
```

APK 输出到 `build/GboardTweaks.apk`。首次构建会生成本地调试签名密钥，后续构建会复用它。
