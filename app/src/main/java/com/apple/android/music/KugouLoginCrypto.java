package com.apple.android.music;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
/** Provider-specific login envelope adapted from CurrentMusicX, not the QR protocol. */
final class KugouLoginCrypto {
    static final String APP_ID="1005", VERSION="20929";
    private static final String SIGN_KEY="OIlwieks28dk2k092lksi2UIkp";
    private static final String PUBLIC_KEY="MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDIAG7QOELSYoIJvTFJhMpe1s/gbjDJX51HBNnEl5HXqTW6lQ7LC8jr9fWZTwusknp+sVGzwd40MwP6U5yDE27M/X1+UR4tvOGOqp94TJtQ1EPnWGWXngpeIW5GxoQGao1rmYWAu6oi1z9XkChrsUdC6DJE5E221wf/4WLFxwAtRQIDAQAB";
    private static final SecureRandom RANDOM=new SecureRandom();
    private static String hex(byte[] bytes) {
        StringBuilder out=new StringBuilder(bytes.length*2);
        for(byte b:bytes) out.append(String.format(Locale.ROOT,"%02x", b&255));
        return out.toString();
    }
    static String md5(String s) throws Exception {
        return hex(MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8)));
    }
    static String newAesKey() {
        byte[] b=new byte[8]; RANDOM.nextBytes(b); return hex(b);
    }
    static String rsaEnvelope(String s) throws Exception {
        byte[] b=s.getBytes(StandardCharsets.UTF_8);
        if(b.length>128) throw new IllegalArgumentException("RSA block too large");
        Cipher c=Cipher.getInstance("RSA/ECB/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,KeyFactory.getInstance("RSA").generatePublic(
            new X509EncodedKeySpec(Base64.getDecoder().decode(PUBLIC_KEY))));
        return hex(c.doFinal(Arrays.copyOf(b,128))).toUpperCase(Locale.ROOT);
    }
    private static Cipher aes(int mode,String key) throws Exception {
        String h=md5(key);
        Cipher c=Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(mode,new SecretKeySpec(h.getBytes(StandardCharsets.US_ASCII),"AES"),
            new IvParameterSpec(h.substring(16).getBytes(StandardCharsets.US_ASCII)));
        return c;
    }
    static String encrypt(String s,String key) throws Exception {
        return hex(aes(Cipher.ENCRYPT_MODE,key).doFinal(s.getBytes(StandardCharsets.UTF_8)));
    }
    static String decrypt(String s,String key) throws Exception {
        if(s.isEmpty()||s.length()%2!=0||s.length()>4194304) throw new IllegalArgumentException("Invalid ciphertext");
        byte[] b=new byte[s.length()/2];
        for(int i=0;i<b.length;i++) b[i]=(byte)Integer.parseInt(s.substring(2*i,2*i+2),16);
        return new String(aes(Cipher.DECRYPT_MODE,key).doFinal(b),StandardCharsets.UTF_8).trim();
    }
    static String loginKey(long ts) throws Exception {return md5(APP_ID+SIGN_KEY+VERSION+ts);}
    static String signature(Map<String,String> params,String body) throws Exception {
        StringBuilder s=new StringBuilder(SIGN_KEY);
        for(Map.Entry<String,String> e:new TreeMap<>(params).entrySet()) s.append(e.getKey()).append('=').append(e.getValue());
        return md5(s.append(body).append(SIGN_KEY).toString());
    }
}
