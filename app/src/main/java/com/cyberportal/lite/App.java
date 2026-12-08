package com.cyberportal.lite;

import android.app.Application;

/** Application: включает файловый лог и перехват необработанных исключений. */
public class App extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        AppLog.init(this);
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, ex) -> {
            try {
                AppLog.e("CPLite/Crash", "uncaught in " + thread.getName(), ex);
            } catch (Throwable ignored) {
            }
            if (prev != null) {
                prev.uncaughtException(thread, ex);
            }
        });
        AppLog.i("CPLite/App", "app started");
    }
}
