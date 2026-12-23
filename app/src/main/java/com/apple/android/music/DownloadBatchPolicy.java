package com.apple.android.music;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** Selection identity includes the exact committed URI, not just the logical song. */
final class DownloadBatchPolicy {
    private DownloadBatchPolicy() {}
    static final class CopyKey {
        private final String libraryKey;
        private final String uri;
        CopyKey(String libraryKey, String uri) {
            this.libraryKey = Objects.requireNonNull(libraryKey);
            this.uri = Objects.requireNonNull(uri);
        }
        @Override public boolean equals(Object other) {
            if (!(other instanceof CopyKey)) return false;
            CopyKey key = (CopyKey) other;
            return libraryKey.equals(key.libraryKey) && uri.equals(key.uri);
        }
        @Override public int hashCode() { return Objects.hash(libraryKey, uri); }
    }
    static Set<CopyKey> retain(Set<CopyKey> selected, Set<CopyKey> visible) {
        Set<CopyKey> result = new HashSet<>(selected);
        result.retainAll(visible);
        return result;
    }
    static Set<CopyKey> toggleAll(Set<CopyKey> selected, Set<CopyKey> visible) {
        return retain(selected, visible).equals(visible) ? new HashSet<>() : new HashSet<>(visible);
    }
    static boolean inUse(String selectedUri, String playingUri) {
        return !selectedUri.isEmpty() && selectedUri.equals(playingUri);
    }
}
