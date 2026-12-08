#!/usr/bin/env python3
"""Regression checks for Android QQ shares; compile the real Kotlin link resolver."""
from pathlib import Path
import subprocess
root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/apple/android/music"
main = (src / "MainActivity.kt").read_text()
adapter = (src / "MusicCatalogAdapters.kt").read_text()
assert "PlaylistLinks.resolve(link, source)" in main and "previewPlaylist(imported)" in main
assert main.index("previewPlaylist(imported)") < main.index("user.saveImportedPlaylist(verified)")
assert all(t in adapter for t in ("fcg_ucc_getcdinfo_byids_cp.fcg", "uniform_get_Dissinfo", 'put("disstid", id)'))
subprocess.run(["sh", str(root / "tests/check_playlist_links.sh")], check=True)
