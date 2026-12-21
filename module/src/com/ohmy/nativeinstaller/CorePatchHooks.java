package com.ohmy.nativeinstaller;

import android.util.Log;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * v1.2 "core patch" hooks inside system_server (process "android"), all OFF by default and
 * fail-safe:
 *   - enable_downgrade : PackageManagerServiceUtils.checkDowngrade (5-arg) swallows -25 for
 *                        non-protected packages. v1.8: isDowngradePermitted is NOT hooked
 *                        (returning true globally let protected packages downgrade too).
 *   - enable_sig_bypass: PackageManagerServiceUtils.verifySignatures returns true for
 *                        non-protected packages that are not part of a shared user.
 * Every hook is wrapped in try/catch and only ever overrides the original behaviour when its
 * switch reads as true AND the package is not protected. Protected prefixes (android,
 * com.android., com.motorola., com.lenovo., com.zui., com.google., com.qualcomm.) are never
 * bypassed; unknown package names are treated as protected.
 */
final class CorePatchHooks {
    private static final String UTILS = "com.android.server.pm.PackageManagerServiceUtils";
    private static final String[] PROTECTED_PREFIXES = {
            "com.android.", "com.motorola.", "com.lenovo.", "com.zui.", "com.google.", "com.qualcomm."
    };
    private static final String PROTECTED_EXACT = "android";

    private static volatile boolean sInstalled;

    /** Per-thread identity of the (old, new) SigningDetails pair we bypassed in verifySignatures. */
    private static final ThreadLocal<BypassState> sBypass = new ThreadLocal<>();

    private static final class BypassState {
        final String pkg;
        final Object oldDetails;
        final Object newDetails;

        BypassState(String pkg, Object oldDetails, Object newDetails) {
            this.pkg = pkg;
            this.oldDetails = oldDetails;
            this.newDetails = newDetails;
        }
    }

    private CorePatchHooks() {
    }

    static void install(ClassLoader cl, String processName) {
        if (!"android".equals(processName)) {
            return;
        }
        if (sInstalled) {
            return;
        }
        try {
            Class<?> utils = Class.forName(UTILS, false, cl);
            hookCheckDowngrade(utils);
            hookVerifySignatures(utils);
            hookSigningDetails(cl);
            hookPreparePackage(cl);
            sInstalled = true;
            HookEntry.log("system_server core-patch hooks installed (all switches default OFF)");
        } catch (Throwable t) {
            HookEntry.log("system_server core-patch hooks FAILED: " + Log.getStackTraceString(t));
        }
    }

    private static Method findMethod(Class<?> clazz, String name, int paramCount) {
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.getName().equals(name) && m.getParameterTypes().length == paramCount
                    && !Modifier.isAbstract(m.getModifiers())) {
                return m;
            }
        }
        return null;
    }

    private static void hookCheckDowngrade(Class<?> utils) {
        try {
            Method m = findMethod(utils, "checkDowngrade", 5);
            if (m == null) {
                HookEntry.log("hook FAILED: checkDowngrade(5) not found");
                return;
            }
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Throwable th = param.getThrowable();
                        if (th == null) {
                            return;
                        }
                        int code = errorCodeOf(th);
                        if (code != -25) {
                            return;
                        }
                        String pkg = packageNameOf(param.args[4]);
                        boolean sw = CorePatchPrefs.get(CorePatchPrefs.KEY_DOWNGRADE);
                        if (!sw) {
                            return;
                        }
                        HookEntry.log("checkDowngrade -25: pkg=" + pkg + " switch=" + sw);
                        if (isProtected(pkg)) {
                            HookEntry.log("downgrade bypass skipped (protected/unknown): " + pkg);
                            return;
                        }
                        param.setThrowable(null);
                        HookEntry.log("checkDowngrade bypassed (-25): pkg=" + pkg);
                    } catch (Throwable t) {
                        HookEntry.log("checkDowngrade hook error: " + t);
                    }
                }
            });
            HookEntry.log("hook installed: " + UTILS + ".checkDowngrade(5)");
        } catch (Throwable t) {
            HookEntry.log("checkDowngrade hook FAILED: " + Log.getStackTraceString(t));
        }
    }

    private static void hookVerifySignatures(Class<?> utils) {
        try {
            Method m = findMethod(utils, "verifySignatures", 7);
            if (m == null) {
                HookEntry.log("hook FAILED: verifySignatures(7) not found");
                return;
            }
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Throwable th = param.getThrowable();
                        // v1.6: boot-time reconcile calls verifySignatures for every package with
                        // (th == null, result == false). Never touch prefs or log there - that
                        // flood (and repeated XSharedPreferences reloads) stalled system_server in v1.5.
                        if (th == null) {
                            return;
                        }
                        int code = errorCodeOf(th);
                        String msg = th.getMessage();
                        boolean mismatch = code == -7
                                || (msg != null && msg.contains("signatures do not match"));
                        if (!mismatch) {
                            return;
                        }
                        boolean sw = CorePatchPrefs.get(CorePatchPrefs.KEY_SIG_BYPASS);
                        HookEntry.log("verifySignatures mismatch: pkg=" + packageNameOfSetting(param.args[0])
                                + " code=" + code + " switch=" + sw
                                + " sharedUser=" + (param.args.length > 1 && param.args[1] != null));
                        if (!sw) {
                            return;
                        }
                        Object oldSetting = param.args.length > 0 ? param.args[0] : null;
                        Object sharedUser = param.args.length > 1 ? param.args[1] : null;
                        String pkg = packageNameOfSetting(oldSetting);
                        if (sharedUser != null) {
                            HookEntry.log("sig bypass skipped (sharedUser): pkg=" + pkg);
                            return;
                        }
                        if (isProtected(pkg)) {
                            HookEntry.log("sig bypass skipped (protected/unknown): pkg=" + pkg);
                            return;
                        }
                        try {
                            Object oldDetails = XposedHelpers.callMethod(oldSetting, "getSigningDetails");
                            Object newDetails = param.args.length > 3 ? param.args[3] : null;
                            if (oldDetails != null && newDetails != null) {
                                // Android 17 InstallPackageHelper.preparePackage() checks
                                // SigningDetails.checkCapability() again after verifySignatures
                                // returns; remember this exact pair so only that follow-up
                                // check is bypassed.
                                sBypass.set(new BypassState(pkg, oldDetails, newDetails));
                            }
                        } catch (Throwable t) {
                            HookEntry.log("could not track signing details: " + t);
                        }
                        param.setThrowable(null);
                        param.setResult(Boolean.TRUE);
                        HookEntry.log("verifySignatures -> true (bypass): pkg=" + pkg);
                    } catch (Throwable t) {
                        HookEntry.log("verifySignatures hook error: " + t);
                    }
                }
            });
            HookEntry.log("hook installed: " + UTILS + ".verifySignatures(7)");
        } catch (Throwable t) {
            HookEntry.log("verifySignatures hook FAILED: " + Log.getStackTraceString(t));
        }
    }

    /** Android 17 calls SigningDetails.checkCapability() directly for replace-existing installs. */
    private static void hookSigningDetails(ClassLoader cl) {
        try {
            Class<?> sd = Class.forName("android.content.pm.SigningDetails", false, cl);
            Method m = findMethod(sd, "checkCapability", 2);
            if (m == null) {
                HookEntry.log("hook FAILED: SigningDetails.checkCapability(2) not found");
                return;
            }
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (Boolean.TRUE.equals(param.getResult())) {
                            return;
                        }
                        BypassState st = sBypass.get();
                        if (st == null) {
                            return;
                        }
                        Object other = param.args.length > 0 ? param.args[0] : null;
                        Object self = param.thisObject;
                        boolean direct = (self == st.newDetails && other == st.oldDetails)
                                || (self == st.oldDetails && other == st.newDetails);
                        if (!direct) {
                            return;
                        }
                        if (!CorePatchPrefs.get(CorePatchPrefs.KEY_SIG_BYPASS)) {
                            return;
                        }
                        param.setResult(Boolean.TRUE);
                        HookEntry.log("checkCapability -> true (bypass): pkg=" + st.pkg
                                + " capability=" + (param.args.length > 1 ? param.args[1] : "?"));
                    } catch (Throwable t) {
                        HookEntry.log("checkCapability hook error: " + t);
                    }
                }
            });
            HookEntry.log("hook installed: android.content.pm.SigningDetails.checkCapability(2)");
        } catch (Throwable t) {
            HookEntry.log("SigningDetails hook FAILED: " + Log.getStackTraceString(t));
        }
    }

    /** Clears the per-thread bypass pair when preparePackage() returns or throws. */
    private static void hookPreparePackage(ClassLoader cl) {
        try {
            Class<?> helper = Class.forName("com.android.server.pm.InstallPackageHelper", false, cl);
            Method m = findMethod(helper, "preparePackage", 1);
            if (m == null) {
                HookEntry.log("hook FAILED: InstallPackageHelper.preparePackage(1) not found");
                return;
            }
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    sBypass.remove();
                }
            });
            HookEntry.log("hook installed: com.android.server.pm.InstallPackageHelper.preparePackage(1)");
        } catch (Throwable t) {
            HookEntry.log("preparePackage hook FAILED: " + Log.getStackTraceString(t));
        }
    }

    private static int errorCodeOf(Throwable th) {
        if (th != null && th.getClass().getName().contains("PackageManagerException")) {
            // AOSP PackageManagerException declares `public final int error` (not errorCode).
            for (String name : new String[]{"error", "errorCode"}) {
                try {
                    return XposedHelpers.getIntField(th, name);
                } catch (Throwable ignored) {
                }
                try {
                    java.lang.reflect.Field f = th.getClass().getDeclaredField(name);
                    f.setAccessible(true);
                    return f.getInt(th);
                } catch (Throwable ignored) {
                }
            }
        }
        return Integer.MIN_VALUE;
    }

    private static String packageNameOf(Object packageInfoLite) {
        if (packageInfoLite == null) {
            return null;
        }
        try {
            Object v = XposedHelpers.getObjectField(packageInfoLite, "packageName");
            if (v instanceof String) {
                return (String) v;
            }
        } catch (Throwable ignored) {
        }
        try {
            Object v = XposedHelpers.callMethod(packageInfoLite, "getPackageName");
            if (v instanceof String) {
                return (String) v;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String packageNameOfSetting(Object packageSetting) {
        if (packageSetting == null) {
            return null;
        }
        try {
            Object v = XposedHelpers.callMethod(packageSetting, "getPackageName");
            if (v instanceof String) {
                return (String) v;
            }
        } catch (Throwable ignored) {
        }
        try {
            Object v = XposedHelpers.getObjectField(packageSetting, "name");
            if (v instanceof String) {
                return (String) v;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static boolean isProtected(String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return true;
        }
        if (PROTECTED_EXACT.equals(pkg)) {
            return true;
        }
        for (String p : PROTECTED_PREFIXES) {
            if (pkg.startsWith(p)) {
                return true;
            }
        }
        return false;
    }
}
