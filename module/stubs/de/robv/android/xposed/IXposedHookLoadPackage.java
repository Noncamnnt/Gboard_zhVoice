package de.robv.android.xposed;

/** Compile-time stub of the Xposed API (real classes come from LSPosed at runtime). */
public interface IXposedHookLoadPackage {
    void handleLoadPackage(de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam lpparam)
            throws Throwable;
}
