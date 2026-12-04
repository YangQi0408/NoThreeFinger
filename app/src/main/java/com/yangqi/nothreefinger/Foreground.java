package com.yangqi.nothreefinger;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;

import java.lang.reflect.Method;
import java.util.List;

/**
 * Resolves which app owns the screen, for the hooked MIUI Home process.
 *
 * ActivityManager.getRunningTasks() returns an empty list for non-system
 * callers on Android 14, so MIUI Home's own RecentsModel is asked first. It is
 * already loaded in that process and needs no extra permission.
 */
final class Foreground {

    private Foreground() {
    }

    static String packageName(Context ctx) {
        String pkg = viaRecentsModel(ctx);
        return pkg != null ? pkg : viaActivityManager(ctx);
    }

    private static String viaRecentsModel(Context ctx) {
        try {
            Class<?> modelCls =
                    ctx.getClassLoader().loadClass("com.miui.home.recents.RecentsModel");
            Method getInstance = modelCls.getMethod("getInstance", Context.class);
            Object model = getInstance.invoke(null, ctx);
            if (model == null) {
                return null;
            }
            Object info = modelCls.getMethod("getRunningTask").invoke(model);
            return componentPackage(info);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String viaActivityManager(Context ctx) {
        try {
            ActivityManager am =
                    (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) {
                return null;
            }
            List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(1);
            if (tasks == null || tasks.isEmpty()) {
                return null;
            }
            return componentPackage(tasks.get(0));
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Reads topActivity (or baseActivity) from a RunningTaskInfo by reflection. */
    private static String componentPackage(Object taskInfo) {
        if (taskInfo == null) {
            return null;
        }
        for (String field : new String[]{"topActivity", "baseActivity"}) {
            try {
                Object value = taskInfo.getClass().getField(field).get(taskInfo);
                if (value instanceof ComponentName) {
                    return ((ComponentName) value).getPackageName();
                }
            } catch (Throwable ignored) {
                // Try the next field.
            }
        }
        return null;
    }
}
