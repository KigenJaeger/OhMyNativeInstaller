package com.ohmy.nativeinstaller;

import android.content.Context;
import android.util.Log;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * LSPosed module: make Motorola's PackageInstaller (com.android.packageinstaller on PRC ROMs)
 * use the stock AOSP flow instead of the Moto (MotoInstallLaunch / MotoUninstallLaunch) flow.
 *
 * On PRC builds InstallStart.onCreate() and UninstallerActivity.onCreate() redirect to the Moto UI
 * whenever:
 *     Build.IS_PRC_PRODUCT && !MotoUtils.shouldUseNativeFlowForPackage(ctx, callingPackage)
 * shouldUseNativeFlowForPackage() only returns true for CTS-signed allowlisted packages, so every
 * normal installer (file manager, browser, Quark, adb) gets the Moto flow. Force it to true and the
 * existing next branch takes over: PackageUtil.isVersionTwoEnabled() is true on Android 17, which
 * launches the untouched AOSP v2 UI (InstallLaunch / UninstallLaunch).
 */
public class HookEntry implements IXposedHookLoadPackage {

    private static final String TAG = "OhMyNativeInstaller";
    private static final String TARGET_PACKAGE = "com.android.packageinstaller";
    private static final String MOTO_UTILS = "com.motorola.packageinstaller.utils.MotoUtils";
    private static final String METHOD = "shouldUseNativeFlowForPackage";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if ("android".equals(lpparam.packageName)) {
            // system_server: only installs the default-OFF core-patch hooks (v1.2).
            log("loaded: pkg=android process=" + lpparam.processName);
            CorePatchHooks.install(lpparam.classLoader, lpparam.processName);
            return;
        }
        if (!TARGET_PACKAGE.equals(lpparam.packageName)) {
            return;
        }
        log("loaded: pkg=" + lpparam.packageName + " process=" + lpparam.processName);
        try {
            XposedHelpers.findAndHookMethod(
                    MOTO_UTILS,
                    lpparam.classLoader,
                    METHOD,
                    Context.class,
                    String.class,
                    new ForceNativeFlow());
            log("hook installed: " + MOTO_UTILS + "." + METHOD);
        } catch (Throwable t) {
            log("hook FAILED: " + Log.getStackTraceString(t));
        }
        V11Hooks.install(lpparam.classLoader);
    }

    static void log(String msg) {
        Log.i(TAG, msg);
        try {
            XposedBridge.log(TAG + ": " + msg);
        } catch (Throwable ignored) {
        }
    }
}
