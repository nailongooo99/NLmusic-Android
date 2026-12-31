#!/usr/bin/env python3
"""Build76 source wiring contracts; not a replacement for Android/Kotlin execution."""
from pathlib import Path
root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/apple/android/music"
def read(name): return (src / name).read_text()
brush, repo, models, screens, runtime, policy, qishui, session, current, community = map(read, [
    "ArtistBrushScreens.kt", "LyricRepository.kt", "MusicModels.kt", "Screens.kt",
    "MusicRuntime.kt", "PreviewDurationPolicy.kt", "QishuiProvider.kt", "QishuiFeedSession.kt",
    "CurrentMusicServices.kt", "CommunityMetadata.kt"
])
checks = {
    "favorites is a local mixed-platform feed": 'FAVORITES("favorites", "我的收藏")' in brush and
        "user.favorites.toList().distinctBy" in brush and "if (favoritesMode)" in brush and
        "LaunchedEffect(sourceKey, pageActive, foreground, favoritesSnapshot)" in brush and
        "favoritesMode || !active" in brush,
    "source selection loads, saves and renders the same choices":
        models.count("LyricSourcePolicy.normalize(") == 2 and "LyricSourcePolicy.choices" in screens,
    "QQ/NetEase/AMLL/Kugou/Qishui priority and verified identity":
        "listOf(Platform.QQ, Platform.NETEASE, Platform.KUGOU," in repo and
        "ordered += amll.await()" in repo and "MusicRuntime.verifiedVersionMatch(song, it)" in repo and
        "LyricSourcePolicy.preferred" in repo and "complete-v7" in repo,
    "CurrentMusic/LRCLIB explicit source and real words": 'LyricSourcePolicy.CURRENT' in repo and
        'LyricSourcePolicy.PUBLIC' in repo and 'row.optBoolean("wSynth")' in current and
        "else LyricsParser.parse(base)" in current and 'query.replace("ncm/lyric?", "ncm/lyric/new?")' in current,
    "public metadata multi-query retains recording verification":
        'mapOf("q" to' in community and "CommunityMatchPolicy.score" in community and 'selectCover(song' in community,
    "six-second sample measured from actual duration with maximum three attempts":
        "actualMs in 5_500L..6_500L" in policy and "catalogMs > 10_000L" in policy and
        "MAX_OTHER_PLATFORMS = 3" in policy and "PreviewDurationPolicy.isSixSecond(actual, catalogDuration)" in runtime and
        "preview.tried.size - 1 >= PreviewDurationPolicy.MAX_OTHER_PLATFORMS" in runtime and
        "music.play(first, 0, queueOrigin = preview.origin)" in runtime and "preview.firstSampleSixSeconds" in runtime,
    "scene metadata uses real platform identity and nested song envelope":
        'entity.obj("feed_mode")' in qishui and 'mode.obj("scene_mode")' in qishui and
        'distinctBy { QishuiScenePolicy.id(it.key) }' in qishui and 'entity.obj("media")?.obj("track_entity")' in qishui,
    "scene requests and list correspond to selected ID":
        'put("scene_mode_id", sceneId' in qishui and 'put("scene_mode_select_time"' in qishui and
        'put("preference_mode_request_count"' in qishui and 'sameQishuiMode' in session and
        'onDailyPlay(daily.items, index)' in screens and 'qishuiModes.groupBy' in screens and
        '登录汽水账号以获取所选场景' in qishui,
    "previous release identity and signing settings preserved":
        'applicationId = "com.apple.android.music"' in (root/"app/build.gradle.kts").read_text() and
        'minSdk = 33' in (root/"app/build.gradle.kts").read_text() and
        'android.enableR8.fullMode=true' in (root/"gradle.properties").read_text() and
        'isMinifyEnabled = true' in (root/"app/build.gradle.kts").read_text(),
}
for name, result in checks.items():
    print(("PASS" if result else "FAIL") + ": " + name)
assert all(checks.values())
print("PASS Build76 source integration checks:", len(checks))
