#!/usr/bin/env python3
"""NLmusic Actions #40 / Release39 targeted regression assertion repair.

Put this file in the current project root and run with Python 3.
Default: apply only if source and old test match. --check is read-only.
This script cannot verify Kotlin semantics or Android runtime behavior.
"""
import argparse
from pathlib import Path
import re
import subprocess
import sys

OLD_LINE = '    "same immutable recent/favorite snapshots for keys and rows": all(x in ui for x in ["val recentItems = sortPlaylist(user.recent.toList()", "val favoriteItems = sortPlaylist(user.favorites.toList()", "items(recentItems,", "items(favoriteItems,"]) and "items(user.recent," not in ui and "items(user.favorites," not in ui,'
NEW_LINE = '    "same immutable recent/favorite snapshots for keys and rows": same_immutable_mine_snapshots(ui),'
HELPER = 'def same_immutable_mine_snapshots(ui):\n    # Accept both the historical direct copy and Release39\'s named copy\n    # followed by two sortPlaylist calls. Keep lazy rows tied to the result.\n    def direct(name, prop):\n        return re.search(\n            rf"(?m)^[ \\t]*val[ \\t]+{name}\\s*=\\s*sortPlaylist\\s*\\("\n            rf"\\s*(?:songs\\s*=\\s*)?user\\s*\\.\\s*{prop}\\s*\\.\\s*toList\\s*\\(\\s*\\)\\s*,",\n            ui,\n        )\n\n    recent = direct("recentItems", "recent")\n    favorite = direct("favoriteItems", "favorites")\n    snapshot = re.search(\n        r"(?m)^[ \\t]*val[ \\t]+favoriteSnapshot\\s*=\\s*user\\s*\\.\\s*favorites"\n        r"\\s*\\.\\s*toList\\s*\\(\\s*\\)[ \\t]*;?[ \\t]*(?://[^\\r\\n]*)?$",\n        ui,\n    )\n    nested = re.search(\n        r"(?m)^[ \\t]*val[ \\t]+favoriteItems\\s*=\\s*sortPlaylist\\s*\\("\n        r"\\s*sortPlaylist\\s*\\(\\s*favoriteSnapshot\\s*,\\s*favoriteSecondSort"\n        r"\\s*,\\s*playCounts\\s*,\\s*favoriteTimes\\s*,?\\s*\\)"\n        r"\\s*,\\s*favoriteSort\\s*,\\s*playCounts\\s*,\\s*favoriteTimes\\s*,?\\s*\\)",\n        ui,\n    )\n    if not recent or not (favorite or (snapshot and nested and snapshot.end() <= nested.start())):\n        return False\n\n    for name in ("recentItems", "favoriteItems"):\n        if not re.search(rf"\\bitems\\s*\\(\\s*(?:items\\s*=\\s*)?{name}\\s*,", ui):\n            return False\n    return not re.search(\n        r"\\bitems\\s*\\(\\s*(?:items\\s*=\\s*)?user\\s*\\.\\s*(?:recent|favorites)\\s*(?=[,)])",\n        ui,\n    )\n'

def same_immutable_mine_snapshots(ui):
    # Accept both the historical direct copy and Release39's named copy
    # followed by two sortPlaylist calls. Keep lazy rows tied to the result.
    def direct(name, prop):
        return re.search(
            rf"(?m)^[ \t]*val[ \t]+{name}\s*=\s*sortPlaylist\s*\("
            rf"\s*(?:songs\s*=\s*)?user\s*\.\s*{prop}\s*\.\s*toList\s*\(\s*\)\s*,",
            ui,
        )

    recent = direct("recentItems", "recent")
    favorite = direct("favoriteItems", "favorites")
    snapshot = re.search(
        r"(?m)^[ \t]*val[ \t]+favoriteSnapshot\s*=\s*user\s*\.\s*favorites"
        r"\s*\.\s*toList\s*\(\s*\)[ \t]*;?[ \t]*(?://[^\r\n]*)?$",
        ui,
    )
    nested = re.search(
        r"(?m)^[ \t]*val[ \t]+favoriteItems\s*=\s*sortPlaylist\s*\("
        r"\s*sortPlaylist\s*\(\s*favoriteSnapshot\s*,\s*favoriteSecondSort"
        r"\s*,\s*playCounts\s*,\s*favoriteTimes\s*,?\s*\)"
        r"\s*,\s*favoriteSort\s*,\s*playCounts\s*,\s*favoriteTimes\s*,?\s*\)",
        ui,
    )
    if not recent or not (favorite or (snapshot and nested and snapshot.end() <= nested.start())):
        return False

    for name in ("recentItems", "favoriteItems"):
        if not re.search(rf"\bitems\s*\(\s*(?:items\s*=\s*)?{name}\s*,", ui):
            return False
    return not re.search(
        r"\bitems\s*\(\s*(?:items\s*=\s*)?user\s*\.\s*(?:recent|favorites)\s*(?=[,)])",
        ui,
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", nargs="?", default=str(Path(__file__).resolve().parent))
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--check", action="store_true", help="read-only check")
    modes.add_argument("--apply", action="store_true", help="apply (also the default)")
    args = parser.parse_args()
    root = Path(args.root).resolve()
    source = root / "app/src/main/java/com/apple/android/music/Screens.kt"
    test = root / "tests/check_actions25_targeted.py"
    if not source.is_file() or not test.is_file():
        print("STOP: place this script in the current NLmusic project root.")
        return 2
    ui = source.read_text(encoding="utf-8")
    if not same_immutable_mine_snapshots(ui):
        print("STOP: expected snapshot/row structure not recognized. No files modified.")
        for i, line in enumerate(ui.splitlines(), 1):
            if re.search(r"\b(?:recentItems|favoriteItems|favoriteSnapshot)\b", line):
                print(f"{i}: {line.strip()}")
        return 2
    print("PASS: captured recent/favorite snapshots and matching lazy rows recognized.")
    before = test.read_bytes()
    content = before.decode("utf-8")
    newline = "\r\n" if "\r\n" in content else "\n"
    content = content.replace("\r\n", "\n")
    if NEW_LINE in content and HELPER in content:
        print("Already repaired. No files modified.")
        if args.check:
            return 0
        return subprocess.run([sys.executable, "-S", str(test)], cwd=root).returncode
    if content.count(OLD_LINE) != 1 or content.count("\nchecks = {") != 1 or "def same_immutable_mine_snapshots(" in content:
        print("STOP: test differs from the expected original. No files modified.")
        return 2
    updated = content.replace(OLD_LINE, NEW_LINE, 1).replace(
        "\nchecks = {", "\n\n" + HELPER + "\nchecks = {", 1
    )
    compile(updated, str(test), "exec")
    if args.check:
        print("PASS: repair available. No files modified.")
        return 0
    try:
        test.write_bytes(updated.replace("\n", newline).encode("utf-8"))
        result = subprocess.run([sys.executable, "-S", str(test)], cwd=root)
        if result.returncode:
            test.write_bytes(before)
            print("STOP: a regression check failed; original test restored.")
            return result.returncode
    except BaseException:
        test.write_bytes(before)
        raise
    print("SUCCESS: only tests/check_actions25_targeted.py was modified.")
    print("Next: run bash tests/check_actions25_targeted.sh in Git Bash or GitHub Actions.")
    return 0

if __name__ == "__main__":
    sys.exit(main())
