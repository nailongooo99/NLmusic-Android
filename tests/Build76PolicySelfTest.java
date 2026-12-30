package com.apple.android.music;
public final class Build76PolicySelfTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        check(ConcurrentFocusRecoveryPolicy.mayRecover(true,true,true,true,false,true,false), "stale focus loss");
        check(!ConcurrentFocusRecoveryPolicy.mayRecover(false,true,true,true,false,true,false), "old player");
        check(!ConcurrentFocusRecoveryPolicy.mayRecover(true,false,true,true,false,true,false), "new command");
        check(!ConcurrentFocusRecoveryPolicy.mayRecover(true,true,false,true,false,true,false), "concurrent disabled");
        check(!ConcurrentFocusRecoveryPolicy.mayRecover(true,true,true,false,false,true,false), "call");
        check(!ConcurrentFocusRecoveryPolicy.mayRecover(true,true,true,true,true,true,false), "already playing");
        check(!ConcurrentFocusRecoveryPolicy.mayRecover(true,true,true,true,false,false,false), "ended");
        check(!ConcurrentFocusRecoveryPolicy.mayRecover(true,true,true,true,false,true,true), "blocked preview or restore");
        check(!ConcurrentFocusRecoveryPolicy.cooledDown(9999,0), "rate limit");
        check(ConcurrentFocusRecoveryPolicy.cooledDown(10000,0), "rate limit boundary");
        check(QishuiClearGrantPolicy.isPreviewModel("p","p","f"), "known preview");
        check(QishuiClearGrantPolicy.isPreviewModel("p","p",""), "missing track vid");
        check(!QishuiClearGrantPolicy.isPreviewModel("f","p","f"), "full vid");
        check(!QishuiClearGrantPolicy.isPreviewModel("f","f","f"), "same track vid");
        check(!QishuiClearGrantPolicy.isPreviewModel("","",""), "unknown is not proof of preview or full");
        System.out.println("PASS 15 focus recovery and preview VID policy cases");
    }
}
