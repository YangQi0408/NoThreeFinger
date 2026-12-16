package com.yangqi.nothreefinger;

import android.content.SharedPreferences;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedModule;

/**
 * Blocks MIUI's multi-finger gesture managers while a listed app is focused.
 *
 * MIUI Home registers its own input monitor for the swipe-up-to-home gesture,
 * while system_server's MiuiMultiFingerGestureManager decides on ACTION_DOWN
 * whether to track the sequence for swipe-down, long-press and split screen.
 */
public final class ThreeFingerHook extends XposedModule {

    private static final String TAG = "NoThreeFinger";
    private static final String HOME_PKG = "com.miui.home";
    private static final String HELPER_CLASS =
            "com.miui.home.recents.InterceptingGestureInputHelper";
    private static final String MANAGER_CLASS =
            "com.miui.server.input.gesture.multifingergesture.MiuiMultiFingerGestureManager";
    private static final String WINDOW_FIELD = "mCurrentFocusedWindow";
    private static final String OWNING_PACKAGE_METHOD = "getOwningPackage";

    /** Fingers at or above this count are candidates for blocking. */
    private static final int MIN_FINGERS = 3;

    private SharedPreferences remote;
    private android.content.Context homeContext;

    /**
     * Foreground package captured on ACTION_DOWN for the current gesture.
     *
     * Once the swipe is recognised the task stack already reports the launcher
     * as resumed, so the value has to be taken before the gesture makes
     * progress and kept for the rest of the stream.
     */
    private String gestureTarget;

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
    }

    @Override
    public void onSystemServerStarting(SystemServerStartingParam param) {
        try {
            hookManager(param);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "manager hook failed", t);
        }
    }

    private void hookManager(SystemServerStartingParam param) throws Throwable {
        Class<?> manager = param.getClassLoader().loadClass(MANAGER_CLASS);
        Method target = manager.getDeclaredMethod("canPerformGesture", android.view.MotionEvent.class);
        if (target.getReturnType() != boolean.class) {
            throw new IllegalStateException("unexpected canPerformGesture return type");
        }
        target.setAccessible(true);
        Field windowField = manager.getDeclaredField(WINDOW_FIELD);
        windowField.setAccessible(true);
        Method getOwningPackage = windowField.getType().getMethod(OWNING_PACKAGE_METHOD);

        hook(target)
                .setPriority(PRIORITY_HIGHEST)
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    try {
                        Object managerInstance = chain.getThisObject();
                        String pkg = FocusedWindow.owningPackage(managerInstance, windowField, getOwningPackage);
                        if (pkg != null && GestureRules.shouldBlock(prefs(), pkg)) {
                            return false;
                        }
                    } catch (Throwable t) {
                        log(Log.WARN, TAG, "manager rule failed", t);
                    }
                    return chain.proceed();
                });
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

        return GestureRules.shouldBlock(prefs(), gestureTarget);
    }

    /**
     * Remote preferences proxy into this module's storage, so the UI process
     * and the hooked process see the same values. A plain
     * getSharedPreferences here would read the hooked process's own directory.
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
    private android.content.Context context(Object helperInstance) {
        if (homeContext != null) {
            return homeContext;
        }
        try {
            java.lang.reflect.Field f = helperInstance.getClass()
                    .getSuperclass().getDeclaredField("mContext");
            f.setAccessible(true);
            Object v = f.get(helperInstance);
            if (v instanceof android.content.Context) {
                homeContext = (android.content.Context) v;
            }
        } catch (Throwable t) {
            log(Log.WARN, TAG, "no context", t);
        }
        return homeContext;
    }
}
