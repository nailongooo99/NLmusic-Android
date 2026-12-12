package com.apple.android.music;

public final class QishuiLoginTraceSelfTest {
    private static int assertions;
    private static void check(boolean pass, String name) {
        assertions++;
        if (!pass) throw new AssertionError(name);
    }
    public static int runAll() {
        assertions = 0;
        check(QishuiLoginTrace.errorCode(1049)==1049, "numeric code");
        check(QishuiLoginTrace.errorCode("1049")==1049, "string code");
        check(QishuiLoginTrace.errorCode(0.0)==0, "integral numeric");
        for (Object bad : new Object[]{null, true, "", "invalid", "0.5", 0.5, "99999999999", Double.NaN, 2147483648L}) {
            check(QishuiLoginTrace.errorCode(bad)==null,"invalid numeric field");
        }
        for (String s : new String[]{"new","unscanned","0","waiting"})
            check(QishuiLoginTrace.status(s)==QishuiLoginTrace.Status.WAITING,"waiting");
        for (String s : new String[]{"1","scanned","scaned"})
            check(QishuiLoginTrace.status(s)==QishuiLoginTrace.Status.SCANNED,"scan");
        for (String s : new String[]{"3","confirmed","success","confirm"})
            check(QishuiLoginTrace.status(s)==QishuiLoginTrace.Status.CONFIRMED,"confirmation");
        for (String s : new String[]{"expired","cancelled","canceled","timeout","-1"})
            check(QishuiLoginTrace.status(s)==QishuiLoginTrace.Status.EXPIRED,"expired");
        QishuiLoginTrace trace = new QishuiLoginTrace(1000);
        trace.add(QishuiLoginTrace.Stage.QR_READY, 1001);
        trace.add(QishuiLoginTrace.Stage.POLL_RESPONSE, 2000, 1049,
            QishuiLoginTrace.status("scanned"));
        trace.add(QishuiLoginTrace.Stage.REJECTED, 2001, 1049,QishuiLoginTrace.Status.NONE);
        trace.finish(2002);
        String denied = trace.summary();
        check(denied.contains("scanReported=true"),"scan recorded");
        check(denied.contains("confirmationReported=false"),"scan not approval");
        check(denied.contains("profileVerified=false"),"rejection not profile");
        check(denied.contains("REJECTED code=1049"),"original error");
        check(!denied.contains("LOCAL_FAILURE"),"preserve terminal reason");
        QishuiLoginTrace confirmed = new QishuiLoginTrace(0);
        confirmed.add(QishuiLoginTrace.Stage.POLL_RESPONSE, 1, 0,QishuiLoginTrace.Status.CONFIRMED);
        confirmed.add(QishuiLoginTrace.Stage.CONFIRMATION_REPORTED, 2);
        confirmed.add(QishuiLoginTrace.Stage.PROFILE_CHECK, 3);
        confirmed.add(QishuiLoginTrace.Stage.PROFILE_OK, 4);
        confirmed.add(QishuiLoginTrace.Stage.SAVED, 5);
        confirmed.finish(6);
        check(confirmed.summary().contains("confirmationReported=true"),"confirmation tracked");
        check(confirmed.summary().contains("profileVerified=true"),"profile tracked");
        check(confirmed.summary().contains(" SAVED"),"save tracked");
        QishuiLoginTrace localSave = new QishuiLoginTrace(0);
        localSave.add(QishuiLoginTrace.Stage.PROFILE_OK, 10);
        localSave.add(QishuiLoginTrace.Stage.LOCAL_SAVE_STARTED, 11);
        localSave.add(QishuiLoginTrace.Stage.LOCAL_SAVE_FAILED, 12, 1, QishuiLoginTrace.Status.NONE);
        localSave.finish(13);
        check(localSave.summary().contains("profileVerified=true"), "verified profile retained");
        check(localSave.summary().contains("LOCAL_SAVE_FAILED code=1"), "specific local save failure");
        check(!localSave.summary().contains(" LOCAL_FAILURE"), "generic failure does not overwrite save failure");
        QishuiLoginTrace deferred = new QishuiLoginTrace(0);
        deferred.add(QishuiLoginTrace.Stage.PROFILE_OK, 10);
        deferred.add(QishuiLoginTrace.Stage.SIGNER_DEFERRED, 11);
        deferred.add(QishuiLoginTrace.Stage.SAVED, 12);
        deferred.finish(13);
        check(deferred.summary().contains("SIGNER_DEFERRED"), "optional signer deferred");
        check(deferred.summary().contains(" SAVED"), "account saved without optional signer");
        check(!deferred.summary().contains(" LOCAL_FAILURE"), "successful save retained");
        QishuiLoginTrace bounded = new QishuiLoginTrace(0);
        for(int i=0;i<100;i++)
            bounded.add(QishuiLoginTrace.Stage.POLL_RESPONSE,i,0,
                QishuiLoginTrace.status("SENSITIVE_EXAMPLE_NOT_FOR_LOGS"));
        String safe = bounded.summary();
        check(safe.contains("pollResponses=100"),"count preserved");
        check(safe.contains("omittedEvents=68"),"bounded");
        check(!safe.contains("SENSITIVE_EXAMPLE"),"raw status never logged");
        check(safe.contains("status=OTHER"),"unknown status normalized");
        bounded.finish(101);
        check(bounded.summary().contains(" LOCAL_FAILURE"),"missing terminal recorded");
        QishuiLoginTrace challenge = new QishuiLoginTrace(0);
        challenge.add(QishuiLoginTrace.Stage.VERIFICATION_UNAVAILABLE, 1, 1049, QishuiLoginTrace.Status.NONE);
        challenge.finish(2);
        check(challenge.summary().contains("VERIFICATION_UNAVAILABLE code=1049"),"actual challenge code");
        return assertions;
    }
    public static void main(String[] args) {
        System.out.println("PASS: "+runAll()+" Qishui diagnostic assertions");
    }
}
