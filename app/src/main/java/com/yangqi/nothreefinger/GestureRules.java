package com.yangqi.nothreefinger;

import android.content.SharedPreferences;

import java.util.Set;

/** Shared rule decision for both hooked processes. */
final class GestureRules {

    private GestureRules() {
    }

    static boolean shouldBlock(SharedPreferences prefs, String foregroundPkg) {
        if (prefs == null) {
            return false;
        }
        if (RemoteStore.isGlobal(prefs)) {
            return true;
        }
        if (foregroundPkg == null) {
            return false;
        }
        Set<String> blocked = prefs.getStringSet(RemoteStore.KEY_BLOCK, null);
        return blocked != null && blocked.contains(foregroundPkg);
    }
}
