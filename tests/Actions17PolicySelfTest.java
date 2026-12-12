package com.apple.android.music;
import java.io.File;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
public class Actions17PolicySelfTest {
    static void expect(boolean value,String label){if(!value)throw new AssertionError(label);}
    static String hash(byte[] b,String algorithm)throws Exception{
        return java.util.HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(b));
    }
    public static void main(String[] args)throws Exception{
        expect(EffectRuntimePolicy.grantValid(100,200,101,201,true),"live owner");
        expect(!EffectRuntimePolicy.grantValid(101,200,101,201,true),"expired membership");
        expect(!EffectRuntimePolicy.grantValid(100,201,101,201,true),"expired monotonic recheck");
        expect(!EffectRuntimePolicy.grantValid(100,200,101,201,false),"changed account");
        expect(EffectRuntimePolicy.smartMatches("42","42",true),"actual song");
        expect(!EffectRuntimePolicy.smartMatches("42","43",true),"preloaded other song");
        expect(!EffectRuntimePolicy.smartMatches("42","42",false),"other provider");
        expect(!EffectRuntimePolicy.smartMatches(null,"42",true),"empty preset");
        expect(!EffectRuntimePolicy.currentRequest(1,2,true,true),"stale async result");
        expect(!EffectRuntimePolicy.currentRequest(2,2,false,true),"stale owner");
        expect(!EffectRuntimePolicy.currentRequest(2,2,true,false),"stale song");
        expect(EffectRuntimePolicy.currentRequest(2,2,true,true),"current async result");
        expect(EffectRuntimePolicy.frameBudget(7_000_000L,60f)==7_000_000L,"native deadline");
        expect(EffectRuntimePolicy.frameBudget(0,120f)==8_333_333L,"120Hz");
        expect(EffectRuntimePolicy.frameBudget(0,144f)==6_944_444L,"144Hz");
        expect(EffectRuntimePolicy.frameBudget(0,Float.NaN)==16_666_667L,"fallback");
        expect(EffectIntegrityPolicy.allowedHost("webfile.yun.kugou.com"),"official CDN");
        expect(EffectIntegrityPolicy.allowedHost("img.kgimg.com"),"official image");
        expect(!EffectIntegrityPolicy.allowedHost("kugou.com.evil.test"),"fake suffix");
        expect(!EffectIntegrityPolicy.allowedHost("evil-kugou.com"),"fake prefix");
        File file=Files.createTempFile("nlmusic-effect", ".data").toFile();
        try{
            byte[] payload="test resource".getBytes(StandardCharsets.UTF_8);
            Files.write(file.toPath(),payload);
            String md5=hash(payload,"MD5"),sha=hash(payload,"SHA-256");
            expect(EffectIntegrityPolicy.verify(file,md5,1024),"MD5 good");
            expect(EffectIntegrityPolicy.verify(file,sha,1024),"SHA256 good");
            expect(!EffectIntegrityPolicy.verify(file,sha,2),"size cap");
            expect(!EffectIntegrityPolicy.verify(file,"bad",1024),"invalid hash");
            Files.write(file.toPath(),"changed resource".getBytes(StandardCharsets.UTF_8));
            expect(!EffectIntegrityPolicy.verify(file,md5,1024),"tampered MD5");
            expect(!EffectIntegrityPolicy.verify(file,sha,1024),"tampered SHA256");
        } finally {file.delete();}
        System.out.println("PASS membership expiry, monotonic deadline, account/song/generation binding, hash/size/host validation, 120/144Hz budgets");
    }
}
