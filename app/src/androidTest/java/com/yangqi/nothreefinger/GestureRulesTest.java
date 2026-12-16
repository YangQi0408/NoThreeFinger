package com.yangqi.nothreefinger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Covers the shared rule and focused-window reader without libxposed runtime. */
@RunWith(AndroidJUnit4.class)
public class GestureRulesTest {

    private SharedPreferences prefs;

    @Before
    public void setUp() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        prefs = context.getSharedPreferences("gesture_rules_test", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
    }

    @Test
    public void globalBlocksEvenWithoutForeground() {
        prefs.edit().putBoolean(RemoteStore.KEY_GLOBAL, true).commit();
        assertTrue(GestureRules.shouldBlock(prefs, null));
        assertTrue(GestureRules.shouldBlock(prefs, "com.example.game"));
    }

    @Test
    public void listBlocksOnlyListedPackage() {
        prefs.edit().putStringSet(RemoteStore.KEY_BLOCK,
                new java.util.HashSet<>(java.util.Arrays.asList("com.example.game"))).commit();
        assertTrue(GestureRules.shouldBlock(prefs, "com.example.game"));
        assertFalse(GestureRules.shouldBlock(prefs, "com.example.other"));
        assertFalse(GestureRules.shouldBlock(prefs, null));
    }

    @Test
    public void missingConfigAndPrefsAllow() {
        assertFalse(GestureRules.shouldBlock(null, "com.example.game"));
        assertFalse(GestureRules.shouldBlock(prefs, "com.example.game"));
    }

    @Test
    public void focusedWindowReaderHandlesNullAndErrors() throws Exception {
        Fixture fixture = new Fixture();
        Field field = Fixture.class.getDeclaredField("mCurrentFocusedWindow");
        field.setAccessible(true);
        Method method = Window.class.getMethod("getOwningPackage");

        fixture.mCurrentFocusedWindow = null;
        assertEquals(null, FocusedWindow.owningPackage(fixture, field, method));

        fixture.mCurrentFocusedWindow = new Window("com.example.game");
        assertEquals("com.example.game", FocusedWindow.owningPackage(fixture, field, method));

        fixture.mCurrentFocusedWindow = new BrokenWindow();
        assertEquals(null, FocusedWindow.owningPackage(fixture, field, method));
    }

    private static final class Fixture {
        private Object mCurrentFocusedWindow;
    }

    public static final class Window {
        private final String pkg;

        Window(String pkg) {
            this.pkg = pkg;
        }

        public String getOwningPackage() {
            return pkg;
        }
    }

    public static final class BrokenWindow {
        public String getOwningPackage() {
            throw new IllegalStateException("boom");
        }
    }
}
