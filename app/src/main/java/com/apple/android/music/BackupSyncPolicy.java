package com.apple.android.music;

final class BackupSyncPolicy {
    static final long LIST_INTERVAL_MS = 2_000L;
    static final long STATS_INTERVAL_MS = 30_000L;
    private BackupSyncPolicy() {}
    static boolean needsDecision(boolean approved, int versions) { return !approved && versions > 0; }
    static boolean due(boolean blocked, boolean listsChanged, boolean statsChanged,
                       long now, long lastAttempt, long lastStatsWrite) {
        if (blocked || now - lastAttempt < LIST_INTERVAL_MS) return false;
        return listsChanged || (statsChanged && now - lastStatsWrite >= STATS_INTERVAL_MS);
    }
    static boolean canRestore(boolean initialized, boolean pending, boolean resume) {
        return initialized && (!pending || resume);
    }
}
