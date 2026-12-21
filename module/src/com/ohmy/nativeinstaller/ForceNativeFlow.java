package com.ohmy.nativeinstaller;

import de.robv.android.xposed.XC_MethodReplacement;

/** Replacement for MotoUtils.shouldUseNativeFlowForPackage(Context, String): always true. */
final class ForceNativeFlow extends XC_MethodReplacement {
    @Override
    protected Object replaceHookedMethod(MethodHookParam param) {
        HookEntry.log("shouldUseNativeFlowForPackage(" + param.args[1] + ") -> true (forced)");
        return Boolean.TRUE;
    }
}
