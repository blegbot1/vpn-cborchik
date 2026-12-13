package com.cyberportal.lite;

import android.app.Application;

/** Application: включает файловый лог и перехват необработанных исключений. */
public class App extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        AppLog.init(this);
        Telemetry.init(this);
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, ex) -> {
            try {
                AppLog.e("CPLite/Crash", "uncaught in " + thread.getName(), ex);
                Telemetry.crash(ex);
                Telemetry.flush(2500);
            } catch (Throwable ignored) {
            }
            if (prev != null) {
                prev.uncaughtException(thread, ex);
            }
        });
        if (Telemetry.isMain()) AppLog.i("CPLite/App", "app started");
    }
}
