package com.apple.android.music;
public final class Build77PoliciesSelfTest {
    private static void check(boolean b, String label) {
        if (!b) throw new AssertionError(label);
        System.out.println("PASS " + label);
    }
    public static void main(String[] args) {
        check(!BilibiliAudioPolicy.eligible("flac","128k",false),"standard never promotes to FLAC");
        check(!BilibiliAudioPolicy.eligible("192k","128k",false),"standard never promotes to higher AAC");
        check(BilibiliAudioPolicy.eligible("64k","128k",false),"standard may fall back to 64k");
        check(BilibiliAudioPolicy.eligible("128k","flac",false),"lossless may fall back to standard");
        String a="qq:source-a", b="wy:source-a";
        SourceHealth.record(a,true,300,0,1000);
        double before=SourceHealth.score(a), unrelated=SourceHealth.score(b);
        for(int i=0;i<3;i++) SourceHealth.recordPlayback(a,false,1000);
        check(SourceHealth.score(a)<before,"actual playback failure lowers health");
        check(SourceHealth.cooling(a,1001),"playback failure cooldown");
        check(SourceHealth.score(b)==unrelated,"platform isolation");
        check(!SourceHealth.cooling(a,50000),"cooldown expires");
        SourceHealth.recordPlayback(a,true,50000);
        check(!SourceHealth.cooling(a,50000),"actual playback recovery");
    }
}
