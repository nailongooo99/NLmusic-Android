package com.apple.android.music;
import java.util.HashMap;
import java.util.Map;
import static com.apple.android.music.KugouVipReceiptPolicy.Action.*;

public final class Build60PolicySelfTest {
    private static int assertions;
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        assertions++;
        System.out.println("PASS " + label);
    }
    public static void main(String[] args) {
        var values = new HashMap<String, Object>();
        values.put("offset:kg:one", 420);
        values.put("alias:wy:alternate", "kg:one");
        check("kg:one".equals(LyricOffsetLookup.exactKey(values, "wy:alternate", "wy:alternate")),
              "verified alias keeps offset across resolved providers");
        check(LyricOffsetLookup.value(values, "kg:one", "wy:alternate") == 420,
              "offset is read from canonical persisted key");
        values.put("alias:kg:other", "kg:missing");
        values.put("offset:kg:other", -250);
        check("kg:other".equals(LyricOffsetLookup.exactKey(values, "kg:other", null)),
              "dangling alias does not hide direct setting");
        values.put("offset:kg:legacy", "wrong-type");
        values.put("kg:legacy", 100);
        check(LyricOffsetLookup.value(values, "kg:legacy", "kg:legacy") == 100,
              "bad typed key falls back to valid legacy integer");
        values.put("offset:kg:one", 0);
        values.put("kg:one", 1500);
        check(LyricOffsetLookup.value(values, "kg:one", "kg:one") == 0,
              "explicit reset to zero is respected over old setting");
        check(LyricOffsetLookup.value(Map.of("offset:kg:one", -70000), "kg:one", "kg:one") == -60000,
              "negative offsets bounded");
        check(LyricOffsetLookup.value(Map.of("offset:kg:one", 70000), "kg:one", "kg:one") == 60000,
              "positive offsets bounded");
        check(LyricOffsetLookup.exactKey(values, "kg:missing", null) == null,
              "unrelated recording cannot inherit unverified offset");
        check(KugouVipReceiptPolicy.action(false, "") == CLAIM, "unclaimed day requests basic benefit");
        check(KugouVipReceiptPolicy.action(true, "tvip") == UPGRADE, "basic benefit only requests upgrade");
        check(KugouVipReceiptPolicy.action(true, "svip") == CHECK_ONLY, "received upgraded day never repeats claim");
        check(KugouVipReceiptPolicy.action(true, "") == CHECK_ONLY, "unknown receipt type does not claim twice");
        check(KugouVipReceiptPolicy.claimAllowsUpgrade(1, 0), "server basic success permits upgrade");
        check(KugouVipReceiptPolicy.claimAllowsUpgrade(0, 131001), "already-received basic may upgrade");
        check(!KugouVipReceiptPolicy.claimAllowsUpgrade(0, 20028), "verification challenge is not bypassed");
        check(!KugouVipReceiptPolicy.upgradeAccepted(0, 42), "failed upgrade is not success");
        check(KugouVipReceiptPolicy.upgradeAccepted(0, 297002), "already upgraded requires history recheck");
        check(!KugouVipReceiptPolicy.hasUpgradedRecord(true, "null"), "null receipt is not confirmed membership");
        check(!KugouVipReceiptPolicy.hasUpgradedRecord(true, "tvip"), "basic receipt alone is not upgraded");
        check(!KugouVipReceiptPolicy.hasUpgradedRecord(false, "svip"), "unclaimed receipt type does not grant access");
        check(KugouVipReceiptPolicy.hasUpgradedRecord(true, "svip"), "provider history confirms upgrade record");
        System.out.println("PASS " + assertions + " Build60 executable host policy assertions");
    }
}
