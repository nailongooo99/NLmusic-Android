package com.apple.android.music;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.HashSet;

public final class Actions20BackupSelfTest {
    private static int passed;
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        passed++;
        System.out.println("PASS " + label);
    }
    public static void main(String[] args) throws Exception {
        byte[] payload = "abc".getBytes(StandardCharsets.UTF_8);
        String digest = BackupVersionPolicy.sha256(payload);
        check(digest.equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"), "SHA-256 known vector");
        String owner = "0123456789ab", foreign = "abcdef012345";
        long now = 1797129728182L;
        String original = BackupVersionPolicy.name(now, owner, digest, "00000000");
        check(BackupVersionPolicy.isVersion(original) && BackupVersionPolicy.time(original) == now, "strict immutable version naming");
        check(BackupVersionPolicy.lineage(original).equals(owner) && BackupVersionPolicy.digest(original).equals(digest), "version metadata roundtrip");
        check(BackupVersionPolicy.matches(original, payload), "intact snapshot validates");
        check(!BackupVersionPolicy.matches(original, new byte[]{97,98}), "partial snapshot rejected");
        check(!BackupVersionPolicy.matches(original, new byte[]{97,98,100}), "corrupted snapshot rejected");
        check(!BackupVersionPolicy.isVersion("../" + original) && !BackupVersionPolicy.isVersion("notes.json"), "unrelated paths not treated as backups");

        List<String> names = new ArrayList<>();
        // Twenty versions on one day and eight older days.
        for (int i=0;i<20;i++) names.add(BackupVersionPolicy.name(now-i*1000L, owner, digest, String.format("%08x", i)));
        for (int i=1;i<=8;i++) names.add(BackupVersionPolicy.name(now-i*86400000L, owner, digest, String.format("%08x", i+30)));
        String other = BackupVersionPolicy.name(now-999999999L, foreign, digest, "00000000");
        names.add(other); names.add("personal.json");
        List<String> remove = BackupVersionPolicy.prune(names, owner);
        check(!remove.contains(original) && !remove.contains(other) && !remove.contains("personal.json"), "pruning never removes newest, foreign or arbitrary documents");
        check(remove.size() == 10, "retain twelve recent plus six older representative days");
        Set<Long> days = new HashSet<>();
        for (String name : names) if (BackupVersionPolicy.lineage(name).equals(owner) && !remove.contains(name)) days.add(BackupVersionPolicy.time(name)/86400000L);
        check(days.size() == 7, "seven distinct daily representatives retained");
        check(BackupSyncPolicy.needsDecision(false, 1), "reinstall with old versions requires explicit decision");
        check(!BackupSyncPolicy.needsDecision(false, 0) && !BackupSyncPolicy.needsDecision(true, 1), "empty or approved folder can sync");
        check(BackupSyncPolicy.due(false, true, false, 2000, 0, 0), "library changes are due after two seconds");
        check(!BackupSyncPolicy.due(false, true, false, 1999, 0, 0), "rapid edits coalesced");
        check(!BackupSyncPolicy.due(false, false, true, 29999, 0, 0) &&
              BackupSyncPolicy.due(false, false, true, 30000, 0, 0), "statistics use thirty-second interval");
        check(!BackupSyncPolicy.due(true, true, true, 90000, 0, 0), "unapproved history blocks automatic writes");
        check(!BackupSyncPolicy.due(false, false, false, 90000, 0, 0), "unchanged library does not generate versions");
        check(!BackupSyncPolicy.canRestore(false, false, false) && !BackupSyncPolicy.canRestore(true, true, false)
              && BackupSyncPolicy.canRestore(true, true, true), "interrupted restore only permits explicit replay");
        Path dir = Files.createTempDirectory("nlmusic-backup-test");
        try {
            Path first = dir.resolve(original);
            Files.write(first, payload);
            String later = BackupVersionPolicy.name(now+1000L, owner, digest, "00000001");
            Path partial = dir.resolve(later);
            Files.write(partial, new byte[]{97});
            check(BackupVersionPolicy.matches(original, Files.readAllBytes(first)) &&
                  !BackupVersionPolicy.matches(later, Files.readAllBytes(partial)),
                  "simulated interrupted new write leaves previous file recoverable");
            Files.delete(partial); Files.delete(first);
        } finally { Files.deleteIfExists(dir); }
        System.out.println(passed + " Actions20 backup policy checks passed.");
    }
}
