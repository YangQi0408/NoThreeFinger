package com.yangqi.nothreefinger;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import io.github.libxposed.api.XposedModule;

/**
 * Swallows MIUI Home's multi-finger "swipe up to go home" gesture while a
 * listed app is in front, so rhythm games keep the foreground.
 *
 * MIUI Home registers its own input monitor, so neither SystemUI nor the
 * three-finger settings keys are involved. The decision happens in
 * InterceptingGestureInputHelper.onInputEvent, which reaches super (and thus
 * goes home) only when no interceptor claimed the event. Returning without
 * calling proceed() keeps the gesture from completing while leaving single-
 * and two-finger navigation untouched.
 */
public final class ThreeFingerHook extends XposedModule {

    private static final String TAG = "NoThreeFinger";
    private static final String HOME_PKG = "com.miui.home";
    private static final String HELPER_CLASS =
            "com.miui.home.recents.InterceptingGestureInputHelper";

    /** Fingers at or above this count are candidates for blocking. */
    private static final int MIN_FINGERS = 3;

    private SharedPreferences remote;
    private Context homeContext;

    /**
     * Foreground package captured on ACTION_DOWN for the current gesture.
     *
     * Once the swipe is recognised the task stack already reports the launcher
     * as resumed, so the value has to be taken before the gesture makes
     * progress and kept for the rest of the stream.
     */
    private String gestureTarget;

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        log(Log.INFO, TAG, "loaded in " + param.getProcessName());
    }

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
        if (!HOME_PKG.equals(param.getPackageName())) {
            return;
        }
        try {
            hookHelper(param);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook failed", t);
        }
    }

    private void hookHelper(PackageLoadedParam param) throws Throwable {
        Class<?> helper = param.getDefaultClassLoader().loadClass(HELPER_CLASS);

        hook(helper.getDeclaredMethod("onInputEvent", android.view.InputEvent.class))
                .setPriority(PRIORITY_HIGHEST)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    if (shouldBlock(chain.getThisObject(), chain.getArg(0))) {
                        return null;   // drop: never reaches super, no go-home
                    }
                    return chain.proceed();
                });

        log(Log.INFO, TAG, "hooked " + HELPER_CLASS);
    }

    private boolean shouldBlock(Object helperInstance, Object ev) {
        if (!(ev instanceof android.view.MotionEvent)) {
            return false;
        }
        android.view.MotionEvent me = (android.view.MotionEvent) ev;
        int action = me.getActionMasked();

        if (action == android.view.MotionEvent.ACTION_DOWN) {
            gestureTarget = Foreground.packageName(context(helperInstance));
        } else if (action == android.view.MotionEvent.ACTION_UP
                || action == android.view.MotionEvent.ACTION_CANCEL) {
            gestureTarget = null;
            return false;
        }

        if (me.getPointerCount() < MIN_FINGERS) {
            return false;
        }

        SharedPreferences p = prefs();
        if (p == null) {
            return false;
        }
        if (RemoteStore.isGlobal(p)) {
            return true;
        }
        return gestureTarget != null && RemoteStore.blockList(p).contains(gestureTarget);
    }

    /**
     * Remote preferences proxy into this module's storage, so the UI process
     * and the hooked process see the same values. A plain
     * getSharedPreferences here would read MIUI Home's own directory instead.
     */
    private SharedPreferences prefs() {
        if (remote != null) {
            return remote;
        }
        try {
            remote = getRemotePreferences(RemoteStore.GROUP);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "remote prefs unavailable", t);
        }
        return remote;
    }

    /** The helper keeps its own Context; reuse it to ask MIUI Home for tasks. */
    private Context context(Object helperInstance) {
        if (homeContext != null) {
            return homeContext;
        }
        try {
            java.lang.reflect.Field f = helperInstance.getClass()
                    .getSuperclass().getDeclaredField("mContext");
            f.setAccessible(true);
            Object v = f.get(helperInstance);
            if (v instanceof Context) {
                homeContext = (Context) v;
            }
        } catch (Throwable t) {
            log(Log.WARN, TAG, "no context", t);
        }
        return homeContext;
    }
}
