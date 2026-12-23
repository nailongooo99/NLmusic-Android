package com.apple.android.music;

import java.util.Set;
import static com.apple.android.music.DownloadBatchPolicy.*;

public final class DownloadBatchPolicySelfTest {
    private static void check(boolean value, String name) {
        if (!value) throw new AssertionError(name);
        System.out.println("PASS " + name);
    }

    public static void main(String[] args) {
        CopyKey a = new CopyKey("kg:1", "content://downloads/1");
        CopyKey alternative = new CopyKey("kg:1", "content://downloads/2");
        CopyKey b = new CopyKey("wy:2", "content://downloads/3");
        CopyKey sameUriOtherSong = new CopyKey("tx:4", "content://downloads/1");
        check(!a.equals(alternative), "different quality copy never inherits selection");
        check(!a.equals(sameUriOtherSong), "identity is scoped to the actual song");
        check(a.equals(new CopyKey("kg:1", "content://downloads/1")), "exact copy equality");
        check(retain(Set.of(a,b), Set.of(alternative,b)).equals(Set.of(b)), "refresh preserves only visible exact copies");
        check(toggleAll(Set.of(a), Set.of(a,b)).equals(Set.of(a,b)), "select all");
        check(toggleAll(Set.of(a,b), Set.of(a,b)).isEmpty(), "clear all");
        check(toggleAll(Set.of(a), Set.of()).isEmpty(), "empty list");
        check(inUse("content://downloads/1", "content://downloads/1"), "protect even paused current copy");
        check(!inUse("content://downloads/2", "content://downloads/1"), "different quality copy remains deletable");
        check(!inUse("content://downloads/1", null), "no current track");
    }
}
