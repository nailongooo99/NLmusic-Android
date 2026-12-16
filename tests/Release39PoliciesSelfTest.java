package com.apple.android.music;

public final class Release39PoliciesSelfTest {
    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
        System.out.println("PASS " + label);
    }
    public static void main(String[] args) {
        check(BilibiliAudioPolicy.quality(30280,"mp4a.40.2",false,false).equals("192k"),"AAC high is not mislabeled 320k");
        check(BilibiliAudioPolicy.quality(30251,"fLaC",true,false).equals("flac"),"FLAC representation");
        check(BilibiliAudioPolicy.quality(30250,"ec-3",false,true).equals("atmos"),"Dolby representation");
        check(!BilibiliAudioPolicy.eligible("atmos","flac",false),"no unrequested Dolby");
        check(!BilibiliAudioPolicy.eligible("192k","320k",true),"strict requested quality");
        check(BilibiliAudioPolicy.eligible("192k","highest",false),"supported fallback");
        check(BilibiliAudioPolicy.rank("flac") > BilibiliAudioPolicy.rank("192k"),"FLAC quality order");
        String key="test:script";
        double before=SourceHealth.score(key);
        for(int i=0;i<3;i++) SourceHealth.record(key,false,2000,0,1000);
        check(SourceHealth.cooling(key,1001),"three failures trigger cooldown");
        check(!SourceHealth.cooling(key,50000),"cooldown expires");
        check(SourceHealth.score(key)<before,"health declines after failures");
        SourceHealth.record(key,true,100,4,50000);
        check(!SourceHealth.cooling(key,50000),"success clears cooldown");
        check(SourceHealth.score(key)>0,"success restores positive score");
    }
}
