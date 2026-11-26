#!/usr/bin/env python3
"""Run the exact Kotlin regex/host constants on the JVM without Android SDK.
This tests the Java URI/Pattern layer, not compilation of Kotlin or live API access.
"""
import json
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/apple/android/music"
link = (src / "PlaylistLinks.kt").read_text(encoding="utf-8")
main = (src / "MainActivity.kt").read_text(encoding="utf-8")
adapter = (src / "MusicCatalogAdapters.kt").read_text(encoding="utf-8")

domains = dict(re.findall(r'"([^"]+)" to Platform\.(\w+)', re.search(
    r'private val platformDomains = mapOf\((.*?)\)\s*// Existing', link, re.S).group(1)))
short_hosts = re.findall(r'"([^"]+)"', re.search(r'private val redirectOnlyHosts = setOf\(([^)]+)\)', link).group(1))
url_pattern = re.search(r'sharedUrlPattern = Regex\("""(.*?)"""', link).group(1)
patterns = {}
for platform in domains.values():
    branch = re.search(r'Platform\.' + platform + r' -> listOf\((.*?)\)\s*(?://[^\n]*\n\s*)*(?:Platform\.|\})', link, re.S).group(1)
    patterns[platform] = [json.loads(v) for v in re.findall(r'"(?:\\.|[^"\\])*"', branch)]
limit = re.search(r'it in 1L\.\.([\d_]+)L', link).group(1)
assert domains == {"y.qq.com": "QQ", "music.163.com": "NETEASE", "kugou.com": "KUGOU", "kuwo.cn": "KUWO", "migu.cn": "MIGU"}
assert 'host == domain || host.endsWith(".$domain")' in link
assert "trustedUri(raw)" in link and "platform = platformForHost(host)" in link
assert "it.userInfo == null && it.port in setOf(-1, 443)" in link
assert "if (trustedUri(target) == null) return@withContext null" in link
assert link.index("if (trustedUri(target) == null)", link.index("target = URL(URL(target), location)")) < link.index("parseCandidate(target, fallback)")
assert 'replace("\\\\&", "&").replace("&amp;", "&", ignoreCase = true)' in link
assert "firstNotNullOfOrNull { parseCandidate(it, fallback) }" in link
assert link.index("parse(input, fallback)?.let") < link.index(".openConnection()")
assert "PlaylistLinks.resolve(link, source)" in main and "previewPlaylist(imported)" in main
assert main.index("previewPlaylist(imported)") < main.index("user.saveImportedPlaylist(verified)")
assert all(t in adapter for t in ("fcg_ucc_getcdinfo_byids_cp.fcg", "uniform_get_Dissinfo", 'put("disstid", id)'))
assert "已识别 QQ 音乐歌单 ID" in main
assert shutil.which("java"), "JDK required for this offline JVM test"

q = lambda s: json.dumps(s, ensure_ascii=False)
java = r"""
import java.net.URI;
import java.util.*;
import java.util.regex.*;

class QqShareFixture {
    static final Map<String,String> DOMAINS = Map.of(@DOMAINS@);
    static final Set<String> SHORT = Set.of(@SHORT@);
    static final Pattern URL = Pattern.compile(@URL@, Pattern.CASE_INSENSITIVE);
    static final Map<String,List<Pattern>> ID = Map.of(@PATTERNS@);
    static String platform(String host) {
        if (host == null) return null;
        host = host.toLowerCase(Locale.ROOT).replaceFirst("\\.$", "");
        for (var entry : DOMAINS.entrySet()) {
            if (host.equals(entry.getKey()) || host.endsWith("." + entry.getKey())) return entry.getValue();
        }
        return null;
    }
    static boolean trusted(URI uri) {
        String host = uri.getHost();
        return "https".equalsIgnoreCase(uri.getScheme()) && host != null &&
            (platform(host) != null || SHORT.contains(host.toLowerCase(Locale.ROOT).replaceFirst("\\.$", ""))) &&
            uri.getUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443);
    }
    static final long LIMIT = @LIMIT@L;
    static String parse(String input) {
        String text = input.trim();
        if (text.length() < 1 || text.length() > 1200) return null;
        if (text.matches("[0-9]{1,20}")) return valid(text);
        Matcher found = URL.matcher(text.replace("\\&", "&").replaceAll("(?i)&amp;", "&"));
        while (found.find()) {
            String candidate = found.group().replaceFirst("[。，、,;；*]+$", "");
            try {
                URI uri = new URI(candidate);
                if (!trusted(uri)) continue;
                String source = platform(uri.getHost());
                if (source == null) continue;
                String target = Objects.toString(uri.getRawPath(), "") + "?" +
                    Objects.toString(uri.getRawQuery(), "") + "#" + Objects.toString(uri.getRawFragment(), "");
                for (Pattern pattern : ID.get(source)) {
                    Matcher match = pattern.matcher(target);
                    if (match.find()) {
                        String result = source.equals("QQ") ? valid(match.group(1)) : match.group(1);
                        if (result != null) return result;
                        break;
                    }
                }
            } catch (java.net.URISyntaxException ignored) {}
        }
        return null;
    }
    static String valid(String id) {
        if (!id.matches("[0-9]{1,20}")) return null;
        try {
            long n = Long.parseLong(id);
            return n >= 1 && n <= LIMIT ? id : null;
        } catch (NumberFormatException e) { return null; }
    }
    static int count = 0;
    static void expect(String label, String input, String expected) {
        String actual = parse(input);
        if (!Objects.equals(expected, actual)) throw new AssertionError(label + ": expected " + expected + ", got " + actual);
        count++;
        System.out.println("PASS " + label);
    }
    static String share(String version, String id) {
        return "https://i2.y.qq.com/n3/other/pages/details/playlist.html?platform=11&appshare=android_qq&appversion="
            + version + "&hosteuin=sample&id=" + id + "&ADTAG=wxfshare";
    }
    public static void main(String[] args) {
        String a = share("21000008", "8165011414"), b = share("20090808", "8956954060");
        expect("reported 21000008 / 8165011414", a, "8165011414");
        expect("reported 20090808 / 8956954060", b, "8956954060");
        expect("Markdown escape", a.replace("&", "\\&"), "8165011414");
        expect("HTML entity", b.replace("&", "&amp;"), "8956954060");
        expect("Chinese share caption", "QQ音乐：“" + a + "”", "8165011414");
        expect("Markdown label truncated, URL complete", "[" + b.substring(0, b.indexOf("&id=")) + "](" + b.replace("&", "\\&") + ")", "8956954060");
        expect("Chinese brackets", "【" + a + "】", "8165011414");
        expect("LX older share", "https://i.y.qq.com/n2/m/share/details/taoge.html?platform=11&id=7217720898&ADTAG=qfshare", "7217720898");
        expect("desktop playlist", "https://y.qq.com/n/ryqq_v2/playlist/8956954060?ADTAG=h5_share_playlist", "8956954060");
        expect("legacy playsquare", "https://y.qq.com/n/yqq/playsquare/123.html", "123");
        expect("numeric 64-bit ID", "8165011414", "8165011414");
        expect("explicit HTTPS port", a.replace("i2.y.qq.com","i2.y.qq.com:443"), "8165011414");
        expect("upper-case host", a.replace("i2.y.qq.com","I2.Y.QQ.COM"), "8165011414");
        expect("spoofed hostname", a.replace("i2.y.qq.com","i2.y.qq.com.evil.test"), null);
        expect("foreign hostname", a.replace("i2.y.qq.com","evil.test"), null);
        expect("userinfo", a.replace("i2.y.qq.com","user@i2.y.qq.com"), null);
        expect("wrong port", a.replace("i2.y.qq.com","i2.y.qq.com:444"), null);
        expect("HTTP downgrade", a.replace("https://","http://"), null);
        expect("invalid ID suffix", share("21000008","8165011414abc"), null);
        expect("invalid path suffix", "https://y.qq.com/n/ryqq/playlist/123abc", null);
        expect("zero ID", share("21000008","0"), null);
        expect("above JS exact integer range", share("21000008","9007199254740992"), null);
        expect("above signed long range", share("21000008","99999999999999999999"), null);
        String[][] examples = {
            {"y.qq.com","/n/ryqq/playlist/8165011414","8165011414","QQ"},
            {"music.163.com","/#/playlist?id=123","123","NETEASE"},
            {"kugou.com","/yy/special/single/123.html","123","KUGOU"},
            {"kuwo.cn","/playlist_detail/123","123","KUWO"},
            {"migu.cn","/v3/music/playlist/123","123","MIGU"}
        };
        for (String[] ex : examples) {
            for (String prefix : new String[]{"","www.","future-share.","a.b.c."}) {
                String host = prefix + ex[0];
                expect("provider " + host, "https://" + host + ex[1], ex[2]);
                if (!ex[3].equals(platform(host))) throw new AssertionError("provider mapping");
            }
            for (String host : new String[]{"fake-" + ex[0], ex[0] + ".evil.test", ex[0] + "evil.test"}) {
                expect("reject " + host, "https://" + host + ex[1], null);
            }
        }
        expect("LX Migu share", "https://h5.nf.migu.cn/app/v4/p/share/playlist/index.html?id=184187437&channel=0146921", "184187437");
        expect("Migu song not playlist", "https://h5.nf.migu.cn/song/index.html?id=123", null);
        expect("QQ fully qualified DNS name", "https://i2.y.qq.com./playlist/123", "123");
        expect("generic shortener not playlist", "https://url.cn/playlist/123?id=123", null);
        expect("NetEase shortener not playlist", "https://163cn.tv/playlist/123?id=123", null);
        for (String url : new String[]{"https://url.cn/example","https://163cn.tv/example","https://c.migu.cn/00bTY6","https://future.a.y.qq.com/playlist/123"}) {
            if (!trusted(URI.create(url))) throw new AssertionError("expected trusted " + url);
            count++; System.out.println("PASS redirect allowed " + url);
        }
        for (String url : new String[]{"https://url.cn.evil.test/x","https://evil.test/?next=https://i2.y.qq.com/playlist/123","https://a.y.qq.com:444/playlist/123","https://y.qq.com@evil.test/playlist/123","http://i2.y.qq.com/playlist/123"}) {
            if (trusted(URI.create(url))) throw new AssertionError("expected blocked " + url);
            count++; System.out.println("PASS redirect blocked " + url);
        }
        System.out.println("PASS " + count + " JVM URI/regex cases (Kotlin/Android runtime not tested)");
    }
}
""".replace("@DOMAINS@", ", ".join(q(d) + ", " + q(p) for d, p in domains.items())).replace(
    "@SHORT@", ", ".join(q(h) for h in short_hosts)).replace("@URL@", q(url_pattern)).replace(
    "@PATTERNS@", ", ".join(q(source) + ", List.of(" + ", ".join(
        "Pattern.compile(" + q(p) + ", Pattern.CASE_INSENSITIVE)" for p in rules) + ")"
        for source, rules in patterns.items())
).replace("@LIMIT@", limit)
with tempfile.TemporaryDirectory() as tmp:
    fixture = Path(tmp) / "QqShareFixture.java"
    fixture.write_text(java, encoding="utf-8")
    subprocess.run(["java", str(fixture)], check=True, timeout=30)
