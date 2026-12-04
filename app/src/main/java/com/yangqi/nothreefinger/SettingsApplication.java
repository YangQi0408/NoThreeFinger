package com.yangqi.nothreefinger;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.android.material.color.DynamicColors;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/** Owns the one service listener for the UI process, including activity recreation. */
public final class SettingsApplication extends Application {
    interface Observer { void onSettingsChanged(); }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Set<Observer> observers = new HashSet<>();
    private XposedService service;
    private SharedPreferences preferences;
    private Set<String> selected = Collections.emptySet();
    private boolean global;
    private boolean ready;
    private boolean saving;
    private boolean error;

    @Override public void onCreate() {
        super.onCreate();
        DynamicColors.applyToActivitiesIfAvailable(this);
        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override public void onServiceBind(XposedService bound) {
                main.post(() -> {
                    service = bound;
                    RemoteStore.attach(bound);
                    refresh();
                });
            }

            @Override public void onServiceDied(XposedService dead) {
                main.post(() -> {
                    RemoteStore.detach(dead);
                    if (service != dead) return;
                    service = null;
                    preferences = null;
                    ready = false;
                    saving = false;
                    notifyObservers();
                });
            }
        });
    }

    void observe(Observer observer) {
        observers.add(observer);
        observer.onSettingsChanged();
    }

    void removeObserver(Observer observer) { observers.remove(observer); }
    Set<String> selected() { return new HashSet<>(selected); }
    boolean global() { return global; }
    boolean ready() { return ready; }
    boolean saving() { return saving; }
    boolean error() { return error; }

    void refresh() {
        if (saving) return;
        XposedService bound = service;
        if (bound == null) {
            ready = false;
            notifyObservers();
            return;
        }
        io.execute(() -> {
            try {
                SharedPreferences remote = bound.getRemotePreferences(RemoteStore.GROUP);
                Set<String> packages = RemoteStore.blockList(remote);
                boolean everywhere = RemoteStore.isGlobal(remote);
                main.post(() -> {
                    if (service != bound) return;
                    preferences = remote;
                    selected = packages;
                    global = everywhere;
                    ready = true;
                    error = false;
                    notifyObservers();
                });
            } catch (RuntimeException exception) {
                Log.w("NoThreeFingerSettings", "Cannot read framework settings", exception);
                main.post(() -> {
                    if (service != bound) return;
                    ready = false;
                    error = true;
                    notifyObservers();
                });
            }
        });
    }

    void setGlobal(boolean value) { save(selected(), value); }

    void toggle(String pkg) {
        Set<String> updated = selected();
        if (!updated.remove(pkg)) updated.add(pkg);
        save(updated, global);
    }

    private void save(Set<String> packages, boolean everywhere) {
        // Never fall back to local prefs: the hook reads the framework store only.
        if (!ready || saving || preferences == null) return;
        SharedPreferences remote = preferences;
        XposedService bound = service;
        saving = true;
        error = false;
        notifyObservers();
        io.execute(() -> {
            boolean saved = false;
            try {
                saved = remote.edit().putStringSet(RemoteStore.KEY_BLOCK, packages)
                        .putBoolean(RemoteStore.KEY_GLOBAL, everywhere).commit();
                saved &= RemoteStore.blockList(remote).equals(packages)
                        && RemoteStore.isGlobal(remote) == everywhere;
            } catch (RuntimeException exception) {
                Log.w("NoThreeFingerSettings", "Cannot save framework settings", exception);
            }
            final boolean success = saved;
            main.post(() -> {
                if (service != bound) return;
                saving = false;
                error = !success;
                if (success) {
                    selected = new HashSet<>(packages);
                    global = everywhere;
                }
                notifyObservers();
            });
        });
    }

    private void notifyObservers() {
        for (Observer observer : new HashSet<>(observers)) observer.onSettingsChanged();
    }
}
