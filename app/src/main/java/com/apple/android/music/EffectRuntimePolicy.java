package com.apple.android.music;

/** Wall time constrains provider expiry; monotonic time bounds verification lifetime. */
final class EffectRuntimePolicy {
    private EffectRuntimePolicy() {}
    static boolean grantValid(long wallNow, long elapsedNow, long expires, long recheckAt, boolean sameSession) {
        return sameSession && expires > wallNow && recheckAt > elapsedNow;
    }
    static boolean smartMatches(String presetSongId, String engineSongId, boolean netease) {
        return netease && presetSongId != null && presetSongId.equals(engineSongId);
    }
    static boolean currentRequest(long request, long current, boolean sameOwner, boolean sameSong) {
        return request == current && sameOwner && sameSong;
    }
    static long frameBudget(long deadline, float refreshHz) {
        if (deadline > 0) return deadline;
        if (Float.isFinite(refreshHz) && refreshHz >= 24f && refreshHz <= 480f)
            return (long)(1_000_000_000.0 / refreshHz);
        return 16_666_667L;
    }
}
