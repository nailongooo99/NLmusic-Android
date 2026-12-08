package com.apple.android.music.auth;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/** Pure-Java test; uses reserved .example domains and never contacts a server. */
public final class BrowserAuthorizationSessionSelfTest {
    private static int assertions;
    private static final String CALLBACK = "https://app.example/auth/callback";
    private static final String ISSUER = "https://issuer.example";
    private static final String AUTH = "https://issuer.example/authorize";
    private static final String TOKEN = "https://issuer.example/token";
    private static BrowserAuthorizationSession.Config config() {
        return new BrowserAuthorizationSession.Config(
                AUTH, TOKEN, CALLBACK, "registered-example-client", "profile", ISSUER, true);
    }
    private static void check(boolean condition, String test) {
        assertions++;
        if (!condition) throw new AssertionError(test);
    }
    private static void throwsException(Runnable code, String test) {
        boolean threw = false;
        try { code.run(); } catch (IllegalArgumentException | IllegalStateException e) { threw = true; }
        check(threw, test);
    }
    private static Map<String,String> params(URI uri) {
        Map<String,String> fields = new LinkedHashMap<>();
        for (String pair : uri.getRawQuery().split("&")) {
            String[] parts = pair.split("=",2);
            fields.put(URLDecoder.decode(parts[0],StandardCharsets.UTF_8),
                    URLDecoder.decode(parts[1],StandardCharsets.UTF_8));
        }
        return fields;
    }
    private static String encoded(String s) {
        return URLEncoder.encode(s,StandardCharsets.UTF_8);
    }
    private static String returned(String state, String extra) {
        return CALLBACK + "?state=" + encoded(state) + "&iss=" + encoded(ISSUER) + extra;
    }

    public static int runAll() throws Exception {
        assertions = 0;
        BrowserAuthorizationSession s = new BrowserAuthorizationSession(config(), 1000);
        URI start = s.begin(1001);
        Map<String,String> p = params(start);
        String state = p.get("state");
        check(start.toString().startsWith(AUTH+"?"),"registered authorization endpoint");
        check("code".equals(p.get("response_type")),"code flow");
        check("registered-example-client".equals(p.get("client_id")),"registered client");
        check(CALLBACK.equals(p.get("redirect_uri")),"exact redirect");
        check("profile".equals(p.get("scope")),"scope");
        check("S256".equals(p.get("code_challenge_method")),"S256");
        check(state.matches("[A-Za-z0-9_-]{43}"),"random state size");
        check(p.get("code_challenge").matches("[A-Za-z0-9_-]{43}"),"challenge size");
        check(!p.containsKey("code_verifier") && !p.containsKey("client_secret"),"no verifier or secret in browser URL");
        throwsException(() -> s.begin(1002),"one launch");
        throwsException(() -> s.takeExchange(1002),"no exchange before callback");
        for(String target:new String[] {
            "http://app.example/auth/callback", "https://app.example.evil.test/auth/callback",
            "https://app.example@evil.test/auth/callback", "https://app.example:443/auth/callback",
            "https://app.example/auth/other", "https://app.example/auth/%63allback",
            "https://app.example/auth/a/../callback"
        }) check(s.accept(target+"?state="+state+"&iss="+encoded(ISSUER)+"&code=example",1003)
                ==BrowserAuthorizationSession.Callback.IGNORED,"reject wrong destination");
        check(s.accept(returned("wrong","&code=example"),1004)==BrowserAuthorizationSession.Callback.IGNORED,"wrong state");
        check(s.accept(returned(state,"&state="+state+"&code=example"),1004)==BrowserAuthorizationSession.Callback.IGNORED,"duplicate state");
        check(s.accept(returned(state,"&code=example&code=other"),1004)==BrowserAuthorizationSession.Callback.IGNORED,"duplicate code");
        check(s.accept(returned(state,"&code=example&%63ode=other"),1004)==BrowserAuthorizationSession.Callback.IGNORED,"encoded duplicate");
        check(s.accept(CALLBACK+"?state="+state+"&code=example",1004)==BrowserAuthorizationSession.Callback.IGNORED,"missing issuer");
        check(s.accept(CALLBACK+"?state="+state+"&iss=https%3A%2F%2Fother.example&code=example",1004)==BrowserAuthorizationSession.Callback.IGNORED,"wrong issuer");
        check(s.accept(returned(state,"&code=example#fragment"),1004)==BrowserAuthorizationSession.Callback.IGNORED,"fragment rejected");
        check(s.accept(returned(state,"&code=example&access_token=hidden"),1004)==BrowserAuthorizationSession.Callback.IGNORED,"no implicit token");
        check(s.accept(returned(state,"&code=example&error=access_denied"),1004)==BrowserAuthorizationSession.Callback.IGNORED,"ambiguous result");
        check(s.accept(returned(state,"&code="),1004)==BrowserAuthorizationSession.Callback.IGNORED,"empty code");
        check(s.accept(returned(state,"&code=%0D%0A"),1004)==BrowserAuthorizationSession.Callback.IGNORED,"control characters");
        check(s.accept(returned(state,"&code=%"),1004)==BrowserAuthorizationSession.Callback.IGNORED,"malformed encoding");
        check(s.accept(returned(state,"&code="+"x".repeat(4097)),1004)==BrowserAuthorizationSession.Callback.IGNORED,"large code");
        check(s.accept(returned(state,"&code=approved%2Bcode"),1005)==BrowserAuthorizationSession.Callback.ACCEPTED,"accept matching code");
        check(s.accept(returned(state,"&code=again"),1006)==BrowserAuthorizationSession.Callback.INACTIVE,"no replay");
        BrowserAuthorizationSession.Exchange exchange = s.takeExchange(1007);
        check(TOKEN.equals(exchange.endpoint().toString()),"registered token endpoint");
        Map<String,String> form=exchange.fields();
        check("authorization_code".equals(form.get("grant_type")),"grant type");
        check(CALLBACK.equals(form.get("redirect_uri")),"same redirect during exchange");
        check("approved+code".equals(form.get("code")),"code decoding");
        check(!form.containsKey("client_secret"),"no embedded secret");
        String calculated=Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(form.get("code_verifier").getBytes(StandardCharsets.US_ASCII)));
        check(calculated.equals(p.get("code_challenge")),"PKCE proof");
        throwsException(() -> s.takeExchange(1008),"no repeated exchange");

        BrowserAuthorizationSession deny=new BrowserAuthorizationSession(config(),2000);
        String d=params(deny.begin(2001)).get("state");
        check(!d.equals(state),"independent sessions");
        check(deny.accept(returned(state,"&code=old"),2002)==BrowserAuthorizationSession.Callback.IGNORED,"old session rejected");
        check(deny.accept(returned(d,"&error=access_denied"),2003)==BrowserAuthorizationSession.Callback.DENIED,"honor provider denial");
        throwsException(() -> deny.takeExchange(2004),"denied cannot exchange");

        BrowserAuthorizationSession expired=new BrowserAuthorizationSession(config(),3000);
        String e=params(expired.begin(3000)).get("state");
        check(expired.accept(returned(e,"&code=late"),303000)==BrowserAuthorizationSession.Callback.EXPIRED,"deadline");
        throwsException(() -> expired.takeExchange(303001),"expired cannot exchange");
        BrowserAuthorizationSession lateExchange=new BrowserAuthorizationSession(config(),4000);
        String le=params(lateExchange.begin(4000)).get("state");
        check(lateExchange.accept(returned(le,"&code=example"),4001)==BrowserAuthorizationSession.Callback.ACCEPTED,"before deadline");
        throwsException(() -> lateExchange.takeExchange(304000),"exchange also expires");
        BrowserAuthorizationSession cancel=new BrowserAuthorizationSession(config(),5000);
        String c=params(cancel.begin(5000)).get("state");
        cancel.cancel();
        check(cancel.accept(returned(c,"&code=example"),5001)==BrowserAuthorizationSession.Callback.INACTIVE,"cancelled callback");
        throwsException(() -> cancel.takeExchange(5002),"cancelled exchange");

        for(String bad:new String[]{"http://app.example/auth/callback","https://app.example@evil.test/auth/callback",
            "https://app.example/auth/callback?x=1","https://app.example/auth/callback#frag",
            "https://app.example:444/auth/callback","https://app.example/auth/../callback",
            "https://app.example/auth/%2Fcallback","javascript:alert(1)"}) {
            throwsException(() -> new BrowserAuthorizationSession.Config(AUTH,TOKEN,bad,"client","",ISSUER,true),
                "invalid registered endpoint");
        }
        throwsException(() -> new BrowserAuthorizationSession.Config(AUTH,TOKEN,AUTH,"client","",ISSUER,true),"distinct redirect");
        throwsException(() -> new BrowserAuthorizationSession.Config(AUTH,TOKEN,CALLBACK,"client","","",true),"issuer required");
        return assertions;
    }
    public static void main(String[] args) throws Exception {
        System.out.println("PASS: " + runAll() + " browser authorization assertions");
    }
}
