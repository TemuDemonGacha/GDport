package com.gdport;

import android.app.Application;
import android.util.Log;

public class GDPortApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                CrashLog.record(this, thread, error);
            } catch (Exception e) {
                Log.e("GDPort", "No se pudo escribir el log de crash", e);
            }
            if (previous != null) {
                previous.uncaughtException(thread, error);
            } else {
                thread.getThreadGroup().uncaughtException(thread, error);
            }
        });
        if (!RuntimeComponents.install()) {
            Log.e("GDPort", "No se pudo cargar el componente Objective-C: " + RuntimeComponents.status());
        }
    }
}
