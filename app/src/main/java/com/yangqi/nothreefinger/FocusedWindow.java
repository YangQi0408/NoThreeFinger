package com.yangqi.nothreefinger;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Reads the owning package of MIUI's focused window through cached reflection. */
final class FocusedWindow {

    private FocusedWindow() {
    }

    static String owningPackage(Object manager, Field windowField, Method getOwningPackage) {
        try {
            Object window = windowField.get(manager);
            if (window == null) {
                return null;
            }
            Object pkg = getOwningPackage.invoke(window);
            return pkg instanceof String ? (String) pkg : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
