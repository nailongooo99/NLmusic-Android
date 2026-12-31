package com.apple.android.music;

import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.SocketException;
import javax.net.ssl.SSLHandshakeException;

public class Release737HttpSelfTest {
    private static int tests;
    private static void expect(boolean value, String why) {
        tests++;
        if (!value) throw new AssertionError(why);
    }
    public static void main(String[] args) {
        expect(LxHttpPolicy.METHODS.size() == 7 && !LxHttpPolicy.METHODS.contains("CONNECT") && !LxHttpPolicy.METHODS.contains("TRACE"), "HTTP methods");
        expect(LxHttpPolicy.failure(new UnknownHostException()).equals("NETWORK_DNS"), "DNS");
        expect(LxHttpPolicy.failure(new SSLHandshakeException("fixture")).equals("NETWORK_TLS"), "TLS");
        expect(LxHttpPolicy.failure(new SocketException("Connection reset")).equals("NETWORK_SOCKET"), "reset");
        expect(LxHttpPolicy.failure(new SocketTimeoutException()).equals("NETWORK_TIMEOUT"), "timeout");
        expect(LxHttpPolicy.failure(new java.util.concurrent.CancellationException()).equals("CANCELLED"), "cancel");
        expect(LxHttpPolicy.status(400).equals("HTTP_BAD_REQUEST"), "400");
        expect(LxHttpPolicy.status(401).equals("HTTP_AUTH_REQUIRED"), "401");
        expect(LxHttpPolicy.status(403).equals("HTTP_FORBIDDEN"), "403");
        expect(LxHttpPolicy.status(404).equals("HTTP_GONE"), "404");
        expect(LxHttpPolicy.status(405).equals("HTTP_METHOD_UNSUPPORTED"), "405");
        expect(LxHttpPolicy.status(410).equals("HTTP_GONE"), "410");
        expect(LxHttpPolicy.status(429).equals("HTTP_RATE_LIMITED"), "429");
        for (int code : new int[]{500, 502, 503}) expect(LxHttpPolicy.status(code).equals("HTTP_SERVER_TEMPORARY"), "5xx");
        expect(LxHttpPolicy.retryAfterMs("12", 0)==12_000, "retry seconds");
        expect(LxHttpPolicy.retryAfterMs("Thu, 01 Jan 1970 00:00:12 GMT", 2000)==10_000, "retry HTTP-date");
        expect(LxHttpPolicy.retryAfterMs("bad", 0)==30_000, "retry default");
        expect(MediaTransferPolicy.errorType("application/json;charset=utf-8"), "200 JSON");
        expect(MediaTransferPolicy.errorType("text/html"), "200 HTML");
        expect(!MediaTransferPolicy.errorType("audio/wav"), "200 audio");
        expect(MediaTransferPolicy.completeResponse(200, null, "32044"), "200 full");
        expect(MediaTransferPolicy.completeResponse(206, "bytes 0-32043/32044", "32044"), "206 full");
        expect(!MediaTransferPolicy.completeResponse(206, "bytes 0-10/32044", "11"), "206 short range");
        expect(!MediaTransferPolicy.completeResponse(206, "bytes 0-32043/32044", "32"), "206 lying length");
        expect(!MediaTransferPolicy.completeResponse(206, "bytes 10-32043/32044", "32034"), "206 offset");
        expect(!MediaTransferPolicy.completeResponse(429, null, null), "429 not media");
        expect(MediaTransferPolicy.completeBytes(32044, 32044L), "exact bytes");
        expect(!MediaTransferPolicy.completeBytes(32043, 32044L), "truncated body");
        expect(!MediaTransferPolicy.completeBytes(0, null), "empty");
        System.out.println("PASS " + tests + " executable JVM HTTP classification, Retry-After and download framing cases");
    }
}
