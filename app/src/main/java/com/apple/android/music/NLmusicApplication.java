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
        // Retire only the former Current account vault; no provider accounts or music data.
        new Thread(() -> {
            try {
                if (getSharedPreferences("nlmusic_current_access_v1", MODE_PRIVATE).getAll().isEmpty()) return;
                java.security.KeyStore keys = java.security.KeyStore.getInstance("AndroidKeyStore");
                keys.load(null);
                if (keys.containsAlias("nlmusic.current.session.v1")) {
                    keys.deleteEntry("nlmusic.current.session.v1");
                }
                deleteSharedPreferences("nlmusic_current_access_v1");
            } catch (Exception error) {
                android.util.Log.w("NLmusic", "Retired account cleanup will retry next launch");
            }
        }, "retire-current-account").start();
    }
}
