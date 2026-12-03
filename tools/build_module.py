#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Build the LSPosed module APK without Gradle.

  aapt2 link  -> javac (against local Xposed stubs + android.jar) -> d8
  -> pack classes.dex -> zipalign -> apksigner

The Xposed API is only a *compile-time* dependency: the stub sources under
module/stubs are compiled to a separate output dir and never packaged, so at
runtime LSPosed's real classes are used.
"""
import os
import shutil
import subprocess
import sys
import zipfile

PROJECT_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
JAVA_HOME = os.environ.get("JAVA_HOME")
SDK = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
if not JAVA_HOME or not SDK:
    sys.exit("Set JAVA_HOME and ANDROID_SDK_ROOT (or ANDROID_HOME) before building.")

WINDOWS = os.name == "nt"
EXE = ".exe" if WINDOWS else ""
BT = os.path.join(SDK, "build-tools", "35.0.0")
ANDROID_JAR = os.path.join(SDK, "platforms", "android-35", "android.jar")
AAPT2 = os.path.join(BT, "aapt2" + EXE)
ZIPALIGN = os.path.join(BT, "zipalign" + EXE)
APKSIGNER = os.path.join(BT, "apksigner.bat" if WINDOWS else "apksigner")
KEYTOOL = os.path.join(JAVA_HOME, "bin", "keytool" + EXE)
D8_JAR = os.path.join(BT, "lib", "d8.jar")

OUT = os.path.join(PROJECT_ROOT, "build")
KS = os.path.join(OUT, "debug.keystore")
KS_PASS = "android"
KS_ALIAS = "androiddebugkey"



def run(cmd):
    print("+", os.path.basename(cmd[0]), " ".join(cmd[1:3]), "...")
    env = dict(os.environ, JAVA_HOME=JAVA_HOME)
    subprocess.check_call(cmd, env=env)


def _method(name):
    """resources.arsc 必须不压缩；dex 也按惯例不压缩（否则 targetSdk>=30 装不上）。"""
    if name == "resources.arsc" or name.endswith(".dex"):
        return zipfile.ZIP_STORED
    return zipfile.ZIP_DEFLATED


def java_sources(root):
    out = []
    for dirpath, _, files in os.walk(root):
        for f in files:
            if f.endswith(".java"):
                out.append(os.path.join(dirpath, f))
    return out


def main():
    javac = os.path.join(JAVA_HOME, "bin", "javac" + EXE)
    java = os.path.join(JAVA_HOME, "bin", "java" + EXE)

    work = os.path.join(OUT, "module")
    shutil.rmtree(work, ignore_errors=True)
    os.makedirs(work)

    # 1) stubs -> classpath only
    stub_cls = os.path.join(work, "stubs")
    os.makedirs(stub_cls)
    run([javac, "--release", "8", "-encoding", "UTF-8", "-cp", ANDROID_JAR,
         "-d", stub_cls] + java_sources(os.path.join(PROJECT_ROOT, "module", "stubs")))

    # 2) module sources
    mod_cls = os.path.join(work, "classes")
    os.makedirs(mod_cls)
    run([javac, "--release", "8", "-encoding", "UTF-8",
         "-cp", ANDROID_JAR + os.pathsep + stub_cls,
         "-d", mod_cls] + java_sources(os.path.join(PROJECT_ROOT, "module", "src")))

    # 3) dex (module classes only — the stubs stay out of the APK)
    dex_out = os.path.join(work, "dex")
    os.makedirs(dex_out)
    classes = []
    for dirpath, _, files in os.walk(mod_cls):
        for f in files:
            if f.endswith(".class"):
                classes.append(os.path.join(dirpath, f))
    run([java, "-cp", D8_JAR, "com.android.tools.r8.D8", "--release",
         "--min-api", "26", "--lib", ANDROID_JAR, "--output", dex_out] + classes)

    # 4) resources + manifest (assets carries xposed_init)
    apk = os.path.join(work, "module_unsigned.apk")
    run([AAPT2, "link", "-o", apk, "-I", ANDROID_JAR,
         "--manifest", os.path.join(PROJECT_ROOT, "module", "AndroidManifest.xml"),
         "-A", os.path.join(PROJECT_ROOT, "module", "assets"),
         "--min-sdk-version", "26", "--target-sdk-version", "34"])

    # 5) pack classes.dex
    #    resources.arsc 必须 STORED（targetSdk >= 30 的硬性要求），dex 也按惯例不压缩。
    packed = os.path.join(work, "module_packed.apk")
    with zipfile.ZipFile(apk) as zin, zipfile.ZipFile(packed, "w", zipfile.ZIP_DEFLATED) as zout:
        for name in zin.namelist():
            data = zin.read(name)
            info = zipfile.ZipInfo(name, date_time=(2024, 1, 1, 0, 0, 0))
            info.compress_type = _method(name)
            zout.writestr(info, data)
        with open(os.path.join(dex_out, "classes.dex"), "rb") as f:
            info = zipfile.ZipInfo("classes.dex", date_time=(2024, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_STORED
            zout.writestr(info, f.read())

    aligned = os.path.join(work, "module_aligned.apk")
    run([ZIPALIGN, "-f", "-p", "4", packed, aligned])

    if not os.path.exists(KS):
        run([KEYTOOL, "-genkeypair", "-keystore", KS, "-alias", KS_ALIAS,
             "-storepass", KS_PASS, "-keypass", KS_PASS, "-keyalg", "RSA",
             "-keysize", "2048", "-validity", "10000", "-dname", "CN=Gboard_zhVoice Debug"])

    final = os.path.join(OUT, "GboardTweaks.apk")
    run([APKSIGNER, "sign", "--ks", KS, "--ks-pass", "pass:" + KS_PASS,
         "--key-pass", "pass:" + KS_PASS, "--out", final, aligned])

    print("\nOK ->", final, os.path.getsize(final), "bytes")
    with zipfile.ZipFile(final) as z:
        print("entries:", [n for n in z.namelist() if n.endswith('.dex') or 'xposed' in n])
    assert_installable(final)


def assert_installable(path):
    """targetSdk >= 30 要求 resources.arsc 不压缩且 4 字节对齐，否则装包报 -124。"""
    import struct
    with zipfile.ZipFile(path) as z:
        for info in z.infolist():
            if info.filename not in ("resources.arsc", "classes.dex"):
                continue
            with open(path, "rb") as f:
                f.seek(info.header_offset)
                hdr = f.read(30)
            nlen, elen = struct.unpack("<HH", hdr[26:30])
            data_off = info.header_offset + 30 + nlen + elen
            if info.compress_type != zipfile.ZIP_STORED or data_off % 4:
                raise SystemExit(
                    "BAD PACKAGING: %s compressed=%s data_off=%d"
                    % (info.filename, info.compress_type != 0, data_off))
            print("check %-14s STORED, data_off=%d (4-aligned)" % (info.filename, data_off))


if __name__ == "__main__":
    main()
