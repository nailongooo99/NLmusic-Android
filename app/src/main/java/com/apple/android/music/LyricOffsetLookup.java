package com.apple.android.music;

import java.util.Map;

/** Typed, deterministic key rules, shared by persistence and host regression tests. */
final class LyricOffsetLookup {
    private LyricOffsetLookup() {}
    static boolean hasValue(Map<String, ?> values, String key) {
        return key != null && !key.isEmpty() &&
            (values.get("offset:" + key) instanceof Integer || values.get(key) instanceof Integer);
    }
    static String exactKey(Map<String, ?> values, String song, String origin) {
        for (String id : new String[]{song, origin}) {
            if (id == null || id.isEmpty()) continue;
            Object alias = values.get("alias:" + id);
            if (alias instanceof String && hasValue(values, (String) alias)) return (String) alias;
            if (hasValue(values, id)) return id;
        }
        return null;
    }
    static int value(Map<String, ?> values, String key, String song) {
        for (String candidate : new String[]{"offset:" + key, key, "offset:" + song, song}) {
            Object v = values.get(candidate);
            if (v instanceof Integer) return Math.max(-60000, Math.min(60000, (Integer) v));
        }
        return 0;
    }
}
