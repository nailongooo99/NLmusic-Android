from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "app/src/main/java/com/apple/android/music"

def require(name, *markers):
    text = (SRC / name).read_text(encoding="utf-8")
    for marker in markers:
        assert marker in text, f"{name}: missing {marker}"

require("PlaylistLinks.kt", "kg-code-", "kg-chain-", "kg-global-", "kw-bd-", "trustedUri")
require("MusicCatalogAdapters.kt", "trackIds", "song/detail", "kg-code-", "kw-bd-", "requirePublicHost")
require("PageResults.kt", "next.failed", "distinctBy", "combined.size > items.size")
require("MainActivity.kt", "appendPage", "completePlaylistQueue", "searchAll", "createLocalPlaylist")
require("UserApiEngine.kt", "ScriptRequestControl", "failureCooldown", "disconnect", "ensureActive")
require("AudioPlayer.kt", "queueIdentity", "StageGate", "queueGeneration", "persistQueueIfChanged")
require("MusicModels.kt", "LocalPlaylistStore", "localPlaylists", "savedPosition", "restoredQueueCurrent")
require("BackupCodec.kt", "localPlaylists", "localIncluded")
require("LocalPlaylistStore.kt", "beginTransaction", "PRIMARY KEY")
require("LyricRepository.kt", "LYRIC_TTL", "complete-v4:", "findVerifiedAlternatives")
print("PASS: comprehensive upgrade source integration markers (not Android runtime tests)")
