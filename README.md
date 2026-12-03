# Gboard_zhVoice

一个第三方 LSPosed 模块，为 Gboard 添加搜狗语音输入，并在工具栏菜单中提供繁简中文快捷切换按钮。

- **搜狗语音输入** · 点击「语音输入」后开始识别，识别结果会输入当前编辑框。语音默认按需启动，结束后自动断开服务。
- **繁简中文切换** · 点击「繁体中文」可切换简体与繁体输入。两个按钮都可在 Gboard 的工具栏编辑界面拖放，位置由 Gboard 保存。

## 维护说明

本仓库按现状分享，作者没有后续维护或更新计划。遇到 Bug、功能失效，或想适配新版 Gboard，欢迎直接 Fork，自行修改和维护。

## 安装与使用

已在 Android 16 上验证 Gboard 18.6.3（18.6.3.1002251336-release-arm64-v8a）。模块使用该版本的 Gboard 内部接口，其他版本需要适配。

1. 安装模块 APK，在 LSPosed 启用模块并勾选 Gboard（`com.google.android.inputmethod.latin`），然后重启 Gboard 进程。
2. 打开「Gboard 增强」，授予录音权限，在测试输入框里弹出一次 Gboard。每次更新模块后也执行一次这步。
3. 键盘弹出后，通过 ADB 启用搜狗语音。随后即可在 Gboard 的九宫格菜单中选择「语音输入」或「繁体中文」。

```sh
adb shell am broadcast -a com.flowpher.gbtweak.VOICE_ON -p com.google.android.inputmethod.latin
```

语音输入会把会话中的录音发送到搜狗语音识别服务。

## 构建

需要 Python 3、JDK 21、Android SDK Platform 35 和 Build-Tools 35.0.0。设置环境变量 `JAVA_HOME` 和 `ANDROID_SDK_ROOT`（或 `ANDROID_HOME`），再运行下面的命令。

```sh
python tools/build_module.py
```

APK 输出到 `build/GboardTweaks.apk`。首次构建会生成本地调试签名密钥，后续构建会复用它。
