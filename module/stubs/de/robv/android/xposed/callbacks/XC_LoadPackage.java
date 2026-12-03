package de.robv.android.xposed.callbacks;

/** Compile-time stub of the Xposed API. */
public class XC_LoadPackage {

    public static class LoadPackageParam {
        public String packageName;
        public String processName;
        public ClassLoader classLoader;
        public boolean isFirstApplication;
        public android.content.pm.ApplicationInfo appInfo;
    }
}
