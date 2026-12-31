package com.apple.android.music;

import java.util.LinkedHashMap;
import java.util.Map;

/** Bounded process-local rolling source health. Cancelled races are not failures. */
final class SourceHealth {
    private static final int MAX = 512;
    private static final Map<String, Sample> entries = new LinkedHashMap<>(32, .75f, true);
    private static final class Sample {
        double success = .75, playback = .75, latency = 1000;
        int consecutive, playbackConsecutive, quality;
        long cooldown, playbackCooldown;
    }
    static synchronized void record(String key, boolean success, long ms, int quality, long now) {
        Sample s = entries.computeIfAbsent(key, k -> new Sample());
        s.success = s.success * .8 + (success ? .2 : 0);
        s.latency = s.latency * .8 + Math.max(0, Math.min(ms, 30000)) * .2;
        if (success) { s.consecutive = 0; s.cooldown = 0; s.quality = quality; }
        else if (++s.consecutive >= 3) s.cooldown = now + Math.min(180000L, s.consecutive * 15000L);
        while (entries.size() > MAX) entries.remove(entries.keySet().iterator().next());
    }
    static synchronized void recordPlayback(String key, boolean played, long now) {
        Sample s = entries.computeIfAbsent(key, k -> new Sample());
        s.playback = s.playback * .75 + (played ? .25 : 0);
        if (played) { s.playbackConsecutive = 0; s.playbackCooldown = 0; }
        else if (++s.playbackConsecutive >= 3) s.playbackCooldown = now + Math.min(180000L, s.playbackConsecutive * 15000L);
        while (entries.size() > MAX) entries.remove(entries.keySet().iterator().next());
    }
    static synchronized boolean cooling(String key, long now) {
        Sample s = entries.get(key); return s != null && Math.max(s.cooldown, s.playbackCooldown) > now;
    }
    static synchronized double score(String key) {
        Sample s = entries.get(key);
        return s == null ? 70 : s.success * 40 + s.playback * 60 - Math.min(25, s.latency / 400) - (s.consecutive + s.playbackConsecutive) * 3 + s.quality * 2;
    }
}
