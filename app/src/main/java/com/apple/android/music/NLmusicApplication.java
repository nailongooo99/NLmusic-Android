package com.apple.android.music;

import android.app.Application;
import android.content.Context;
import android.os.Process;

/** Minimal, independent startup boundary. No Kotlin, Compose, Media3 or logging dependency. */
public final class NLmusicApplication extends Application {
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        try {
            EmergencyCrashCollector.install(this);
        } catch (Throwable error) {
            android.util.Log.e("NLmusic", "Emergency crash handler unavailable", error);
        }
    }
    @Override public void onCreate() {
        super.onCreate();
    }
}
