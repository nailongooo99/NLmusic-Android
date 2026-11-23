package com.apple.android.music

import android.content.SharedPreferences

/** SharedPreferences adapter kept separate from the guard's pure transition policy. */
internal class AndroidGlassStartupStore(private val prefs: SharedPreferences) : GlassStartupGuard.Store {
    override fun getBoolean(key: String, default: Boolean) = prefs.getBoolean(key, default)

    override fun commit(changes: Map<String, Boolean?>): Boolean {
        val editor = prefs.edit()
        changes.forEach { (key, value) ->
            if (value == null) editor.remove(key) else editor.putBoolean(key, value)
        }
        return editor.commit()
    }
}
