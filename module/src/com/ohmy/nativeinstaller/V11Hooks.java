package com.ohmy.nativeinstaller;

import android.content.pm.PackageInfo;
import android.util.Log;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedHelpers;

/**
 * v1.1 additions, both inside com.android.packageinstaller only:
 *  1. Telemetry: make PiaStagesLatencyTracker.stopRecordingAndLog() a no-op, so the AOSP v2 flow
 *     no longer writes StatsLog atom 1320 (session id + stage latency). Purely informational; does
 *     not touch install logic.
 *  2. Stale "Update" label: AOSP v2 computes InstallRepository.isAppUpdating once when the
 *     confirmation screen is created. If the app is uninstalled while the installer UI stays in the
 *     back stack, resuming it still shows "Update". On every InstallationFragment.onResume we
 *     re-check whether the package is currently installed (InstallRepository.isAppUpdating) and, if
 *     the cached boolean on the InstallUserActionRequired stage is stale, patch it and redraw.
 *     Fail-safe: any failure here is logged and ignored; the original UI keeps working.
 */
final class V11Hooks {
    private static final String TRACKER = "com.android.packageinstaller.stats.PiaStagesLatencyTracker";
    private static final String FRAGMENT = "com.android.packageinstaller.v2.ui.fragments.InstallationFragment";
    private static final int ACTION_REASON_USER_ACTION = 2;

    private V11Hooks() {
    }

    static void install(ClassLoader cl) {
        // 1) telemetry atom 1320 -> no-op
        try {
            Class<?> tracker = XposedHelpers.findClass(TRACKER, cl);
            XposedHelpers.findAndHookMethod(tracker, "stopRecordingAndLog", XC_MethodReplacement.DO_NOTHING);
            HookEntry.log("hook installed: " + TRACKER + ".stopRecordingAndLog -> no-op");
        } catch (Throwable t) {
            HookEntry.log("telemetry hook FAILED: " + Log.getStackTraceString(t));
        }

        // 2) refresh stale "update" state on resume
        try {
            Class<?> fragment = XposedHelpers.findClass(FRAGMENT, cl);
            XposedHelpers.findAndHookMethod(fragment, "onResume", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        refreshUpdateState(param.thisObject);
                    } catch (Throwable t) {
                        HookEntry.log("refreshUpdateState FAILED: " + Log.getStackTraceString(t));
                    }
                }
            });
            HookEntry.log("hook installed: " + FRAGMENT + ".onResume -> refreshAppUpdating");
        } catch (Throwable t) {
            HookEntry.log("refresh hook FAILED: " + Log.getStackTraceString(t));
        }
    }

    private static void refreshUpdateState(Object fragment) {
        if (fragment == null) {
            return;
        }
        Object stage = XposedHelpers.callMethod(fragment, "getCurrentInstallStage");
        if (stage == null || !stage.getClass().getName().endsWith(".InstallUserActionRequired")) {
            return;
        }
        int actionReason = XposedHelpers.getIntField(stage, "actionReason");
        if (actionReason != ACTION_REASON_USER_ACTION) {
            return;
        }
        Object launch = XposedHelpers.getObjectField(fragment, "mInstallActionListener");
        if (launch == null) {
            return;
        }
        Object repo = XposedHelpers.getObjectField(launch, "installRepository");
        if (repo == null) {
            return;
        }
        PackageInfo info = (PackageInfo) XposedHelpers.getObjectField(repo, "newPackageInfo");
        if (info == null) {
            return;
        }
        boolean fresh = (Boolean) XposedHelpers.callMethod(repo, "isAppUpdating", info);
        boolean cached = XposedHelpers.getBooleanField(stage, "isAppUpdating");
        if (fresh != cached) {
            XposedHelpers.setBooleanField(stage, "isAppUpdating", fresh);
            XposedHelpers.callMethod(fragment, "updateUI");
            HookEntry.log("stale update state fixed: pkg=" + info.packageName + " " + cached + " -> " + fresh);
        }
    }
}
