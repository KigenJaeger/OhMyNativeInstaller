package com.ohmy.nativeinstaller;

import android.content.ContentResolver;
import android.provider.Settings;

import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedHelpers;

/**
 * Reads the user-facing switches written by SettingsActivity.
 *
 * v1.6: XSharedPreferences proved unreliable inside system_server on this ROM (LSPosed relay
 * returns an empty map even though the file exists), so the primary channel is now a mirror in
 * Settings.Global (written by SettingsActivity, which is granted WRITE_SECURE_SETTINGS).
 * XSharedPreferences is only a fallback when the Settings.Global key has never been written.
 * Every failure still means "disabled".
 */
final class CorePatchPrefs {
    static final String PREFS_NAME = "corepatch";
    static final String KEY_DOWNGRADE = "enable_downgrade";
    static final String KEY_SIG_BYPASS = "enable_sig_bypass";
    static final String KEY_TESTONLY = "enable_testonly_bypass";

    private static final String GLOBAL_PREFIX = "ohmy_corepatch_";

    private static XSharedPreferences sPrefs;
    private static ContentResolver sResolver;
    private static String sLastDiag;

    private CorePatchPrefs() {
    }

    static String globalKey(String key) {
        return GLOBAL_PREFIX + key;
    }

    static synchronized boolean get(String key) {
        try {
            ContentResolver cr = resolver();
            if (cr != null) {
                String gk = globalKey(key);
                int v = Settings.Global.getInt(cr, gk, -1);
                if (v >= 0) {
                    boolean value = v != 0;
                    diag(key, value, "global");
                    return value;
                }
            }
        } catch (Throwable t) {
            HookEntry.log("global prefs read FAILED for '" + key + "': " + t);
        }
        try {
            if (sPrefs == null) {
                sPrefs = new XSharedPreferences(BuildConfigInfo.MODULE_PACKAGE, PREFS_NAME);
            }
            sPrefs.reload();
            boolean value = sPrefs.getBoolean(key, false);
            diag(key, value, "xprefs");
            return value;
        } catch (Throwable t) {
            HookEntry.log("prefs read FAILED, treating '" + key + "' as off: " + t);
            sPrefs = null;
            return false;
        }
    }

    private static ContentResolver resolver() {
        if (sResolver != null) {
            return sResolver;
        }
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = XposedHelpers.callStaticMethod(at, "currentActivityThread");
            if (thread == null) {
                return null;
            }
            Object ctx = XposedHelpers.callMethod(thread, "getSystemContext");
            if (ctx == null) {
                return null;
            }
            Object cr = XposedHelpers.callMethod(ctx, "getContentResolver");
            if (cr instanceof ContentResolver) {
                sResolver = (ContentResolver) cr;
            }
        } catch (Throwable t) {
            HookEntry.log("system context unavailable for prefs: " + t);
        }
        return sResolver;
    }

    /** Concise diagnostics: log only when the observed value/source changes. */
    private static void diag(String key, boolean value, String source) {
        try {
            String desc = "key=" + key + " value=" + value + " source=" + source;
            if (!desc.equals(sLastDiag)) {
                sLastDiag = desc;
                HookEntry.log("prefs: " + desc);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Holder avoids referencing SettingsActivity's package/constants from system_server. */
    static final class BuildConfigInfo {
        static final String MODULE_PACKAGE = "com.ohmy.nativeinstaller";
    }
}
