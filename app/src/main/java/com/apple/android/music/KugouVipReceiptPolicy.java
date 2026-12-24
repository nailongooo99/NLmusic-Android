package com.apple.android.music;

/** No local grant. Decide whether to request a reward from confirmed provider data. */
final class KugouVipReceiptPolicy {
    enum Action { CLAIM, UPGRADE, CHECK_ONLY }
    private KugouVipReceiptPolicy() {}
    static Action action(boolean received, String type) {
        if (!received) return Action.CLAIM;
        return "tvip".equalsIgnoreCase(type) ? Action.UPGRADE : Action.CHECK_ONLY;
    }
    static boolean accepted(int status, int errorCode) {
        return status == 1 && errorCode == 0;
    }
    static boolean claimAllowsUpgrade(int status, int errorCode) {
        return accepted(status, errorCode) || errorCode == 131001;
    }
    static boolean upgradeAccepted(int status, int errorCode) {
        return accepted(status, errorCode) || errorCode == 20030 ||
            errorCode == 131001 || errorCode == 297002;
    }
    static boolean hasUpgradedRecord(boolean received, String type) {
        return received && type != null && !type.isBlank() && !"null".equalsIgnoreCase(type) &&
            !"tvip".equalsIgnoreCase(type);
    }
}
