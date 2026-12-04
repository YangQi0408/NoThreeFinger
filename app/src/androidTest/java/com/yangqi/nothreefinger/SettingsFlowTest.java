package com.yangqi.nothreefinger;

import static org.junit.Assert.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.os.SystemClock;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.material.materialswitch.MaterialSwitch;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.service.IXposedScopeCallback;
import io.github.libxposed.service.IXposedService;

/** Exercises the real service library with a fake framework Binder, not the gesture hook. */
@RunWith(AndroidJUnit4.class)
public class SettingsFlowTest {
    @Test public void frameworkSettingsSurviveUiRecreationAndWrites() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SettingsApplication app = (SettingsApplication) context.getApplicationContext();
        // Deliberately conflict with the framework store: UI must never read this value.
        context.getSharedPreferences("config", 0).edit()
                .putStringSet("block_list", Collections.singleton("local.wrong.package")).commit();
        FakeFramework framework = new FakeFramework();
        framework.map.put("block_list", new HashSet<>(Collections.singleton("com.android.settings")));
        framework.map.put("block_everywhere", false);
        try (ActivityScenario<SettingsActivity> scenario = ActivityScenario.launch(SettingsActivity.class)) {
            scenario.onActivity(activity -> {
                assertFalse(app.ready());
                assertFalse(activity.findViewById(R.id.global_switch).isEnabled());
            });
            Bundle extras = new Bundle();
            extras.putBinder("binder", framework);
            context.getContentResolver().call(Uri.parse("content://com.yangqi.nothreefinger.XposedService"),
                    IXposedService.SEND_BINDER, null, extras);
            await(() -> app.ready() && !app.saving());
            assertEquals(Collections.singleton("com.android.settings"), selection(app));
            scenario.recreate();
            await(() -> app.ready() && !app.saving());
            scenario.onActivity(activity -> {
                assertEquals("配置已连接", ((TextView) activity.findViewById(R.id.status_title)).getText().toString());
                assertTrue(activity.findViewById(R.id.global_switch).isEnabled());
                assertEquals(Collections.singleton("com.android.settings"), app.selected());
                ((MaterialSwitch) activity.findViewById(R.id.global_switch)).performClick();
            });
            await(() -> !app.saving() && app.global());
            assertEquals(true, framework.map.get("block_everywhere"));
            scenario.onActivity(activity -> app.toggle("com.android.settings"));
            await(() -> !app.saving() && app.selected().isEmpty());
            assertEquals(Collections.emptySet(), framework.map.get("block_list"));
            scenario.onActivity(activity -> {
                app.toggle("com.android.settings");
            });
            await(() -> !app.saving() && app.selected().contains("com.android.settings"));
            scenario.onActivity(activity -> app.setGlobal(false));
            await(() -> !app.saving() && !app.global());
            assertFalse(framework.map.toString().contains("local.wrong.package"));
            assertTrue(framework.writes >= 4);
            assertEquals("config", framework.lastGroup);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            Bitmap image = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
            try (FileOutputStream out = new FileOutputStream(new File(context.getExternalFilesDir(null), "md3-connected-test.png"))) {
                image.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            image.recycle();
            framework.failWrites = true;
            scenario.onActivity(activity -> app.setGlobal(true));
            await(() -> !app.saving() && app.error());
            scenario.onActivity(activity -> assertFalse(app.global()));
            assertEquals(false, framework.map.get("block_everywhere"));
        }
    }

    private Set<String> selection(SettingsApplication app) {
        Set<String> result = new HashSet<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> result.addAll(app.selected()));
        return result;
    }

    private interface Condition { boolean evaluate(); }
    private void await(Condition condition) {
        long deadline = SystemClock.uptimeMillis() + 6000;
        AtomicBoolean done = new AtomicBoolean();
        do {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> done.set(condition.evaluate()));
            if (done.get()) return;
            SystemClock.sleep(25);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Settings state did not settle within 6 seconds");
    }

    private static final class FakeFramework extends IXposedService.Stub {
        final Map<String, Object> map = Collections.synchronizedMap(new HashMap<>());
        volatile int writes;
        volatile String lastGroup;
        volatile boolean failWrites;
        @Override public int getApiVersion() { return 101; }
        @Override public String getFrameworkName() { return "Instrumentation fake"; }
        @Override public String getFrameworkVersion() { return "101"; }
        @Override public long getFrameworkVersionCode() { return 101; }
        @Override public long getFrameworkProperties() { return PROP_CAP_REMOTE; }
        @Override public List<String> getScope() { return Collections.singletonList("com.miui.home"); }
        @Override public void requestScope(List<String> packages, IXposedScopeCallback callback) { }
        @Override public void removeScope(List<String> packages) { }
        @Override public Bundle requestRemotePreferences(String group) {
            lastGroup = group;
            Bundle result = new Bundle();
            result.putSerializable("map", new HashMap<>(map));
            return result;
        }
        @SuppressWarnings("unchecked")
        @Override public void updateRemotePreferences(String group, Bundle diff) throws RemoteException {
            if (failWrites) throw new RemoteException("Expected test failure");
            lastGroup = group;
            if (diff.getBoolean("clear")) map.clear();
            Set<String> delete = (Set<String>) diff.getSerializable("delete");
            if (delete != null) delete.forEach(map::remove);
            Map<String, Object> put = (Map<String, Object>) diff.getSerializable("put");
            if (put != null) map.putAll(put);
            writes++;
        }
        @Override public void deleteRemotePreferences(String group) { map.clear(); }
        @Override public String[] listRemoteFiles() { return new String[0]; }
        @Override public ParcelFileDescriptor openRemoteFile(String name) { return null; }
        @Override public boolean deleteRemoteFile(String name) { return false; }
    }
}
