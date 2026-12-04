package com.yangqi.nothreefinger;

import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

import io.github.libxposed.service.XposedService;

/**
 * Bridges the settings UI to the Xposed framework's remote preferences.
 *
 * getRemotePreferences() on the hooked side reads the framework's own store,
 * not this app's data directory, and that store is read-only inside hooked
 * apps. The UI therefore has to write through the framework service, which
 * {@link SettingsApplication} owns. Until that service binds, the UI stays
 * read-only rather than falling back to a local file the hook cannot see.
 */
public final class RemoteStore {

    /** Name passed to getRemotePreferences on both sides. */
    public static final String GROUP = "config";

    public static final String KEY_BLOCK = "block_list";
    public static final String KEY_GLOBAL = "block_everywhere";

    private static volatile XposedService service;

    private RemoteStore() {
    }

    public static void attach(XposedService svc) {
        service = svc;
    }

    public static void detach(XposedService svc) {
        if (service == svc) {
            service = null;
        }
    }

    /**
     * The framework store only. There is deliberately no local fallback: a
     * local file would let the UI show selections the hook can never read.
     */
    public static Set<String> blockList(SharedPreferences p) {
        if (p == null) return new HashSet<>();
        Set<String> raw = p.getStringSet(KEY_BLOCK, null);
        return raw == null ? new HashSet<>() : new HashSet<>(raw);
    }

    public static boolean isGlobal(SharedPreferences p) {
        return p != null && p.getBoolean(KEY_GLOBAL, false);
    }
}
