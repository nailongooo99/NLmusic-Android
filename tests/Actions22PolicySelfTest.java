package com.apple.android.music;

import java.util.Map;

/** JVM-only mathematical/cryptographic checks; no network or real credentials. */
public final class Actions22PolicySelfTest {
    private static void require(boolean ok,String label) {
        if (!ok) throw new AssertionError(label);
    }
    public static void main(String[] args) throws Exception {
        int samples=0;
        for(int r=0;r<=255;r+=17) for(int g=0;g<=255;g+=17) for(int b=0;b<=255;b+=17) {
            int background=0xff000000 | r<<16 | g<<8 | b;
            // Both worst-case and representative sample decisions; contrast after alpha compositing.
            for(double sample:new double[]{0,.25,.5,.75,1}) {
                int surface=BrushContrastPolicy.controlComposite(0xff202024,background,
                    BrushContrastPolicy.controlVeil(sample));
                for(double alpha:new double[]{.7,BrushContrastPolicy.iconAlpha(sample),.9}) {
                    int ink=BrushContrastPolicy.controlComposite(0xffffffff,surface,alpha);
                    require(BrushContrastPolicy.contrast(ink,surface)>=3.0,"icon contrast");
                }
                require(BrushContrastPolicy.contrast(0xffff4d6d,surface)>=3.0,"favorite contrast");
                require(BrushContrastPolicy.contrast(0xff92929b,surface)>=3.0,"rail contrast");
                samples++;
            }
        }
        String key="0123456789abcdef";
        String sample="{\"test\":\"fictional data\"}";
        String cipher=KugouLoginCrypto.encrypt(sample,key);
        require(sample.equals(KugouLoginCrypto.decrypt(cipher,key)),"AES roundtrip");
        require(KugouLoginCrypto.rsaEnvelope(sample).matches("[A-F0-9]{256}"),"RSA envelope");
        require(KugouLoginCrypto.newAesKey().matches("[0-9a-f]{16}"),"AES key format");
        require(KugouLoginCrypto.signature(Map.of("b","2","a","1"),sample)
            .equals(KugouLoginCrypto.signature(Map.of("a","1","b","2"),sample)),"signature sort");
        require(KugouLoginCrypto.md5("abc").equals("900150983cd24fb0d6963f7d28e17f72"),"MD5 vector");
        System.out.println("PASS "+samples+" contrast cases and 5 synthetic KuGou crypto checks");
    }
}
