#!/usr/bin/env python3
"""NLmusic: conservative diagnostic / conditional repair for Actions #40.

Default: read-only. --apply changes only the old source assertion if the
current Screens.kt still satisfies its safety contract. Unknown layouts,
missing snapshots, and direct mutable-list rows are NOT automatically fixed.
"""
import argparse
from pathlib import Path
import re
import subprocess
import sys

OLD_LINE = '    "same immutable recent/favorite snapshots for keys and rows": all(x in ui for x in ["val recentItems = sortPlaylist(user.recent.toList()", "val favoriteItems = sortPlaylist(user.favorites.toList()", "items(recentItems,", "items(favoriteItems,"]) and "items(user.recent," not in ui and "items(user.favorites," not in ui,'
NEW_LINE = '    "same immutable recent/favorite snapshots for keys and rows": same_immutable_mine_snapshots(ui),'
HELPER = 'def same_immutable_mine_snapshots(ui):\n    # Whitespace and named arguments do not affect Kotlin\'s list snapshot semantics.\n    # Keep the original guarantees: sort a detached copy of each live list,\n    # feed the captured values to lazy items(), and reject direct live-list rows.\n    for name, prop in (("recentItems", "recent"), ("favoriteItems", "favorites")):\n        declaration = (\n            rf"(?m)^[ \\t]*val[ \\t]+{name}\\s*=\\s*sortPlaylist\\s*\\("\n            rf"\\s*(?:songs\\s*=\\s*)?user\\s*\\.\\s*{prop}\\s*\\.\\s*toList"\n            r"\\s*\\(\\s*\\)\\s*(?=[,)])"\n        )\n        rows = rf"\\bitems\\s*\\(\\s*(?:items\\s*=\\s*)?{name}\\s*,"\n        if not re.search(declaration, ui) or not re.search(rows, ui):\n            return False\n    live_rows = r"\\bitems\\s*\\(\\s*(?:items\\s*=\\s*)?user\\s*\\.\\s*(?:recent|favorites)\\s*(?=[,)])"\n    return not re.search(live_rows, ui)\n'

def same_immutable_mine_snapshots(ui):
    # Whitespace and named arguments do not affect Kotlin's list snapshot semantics.
    # Keep the original guarantees: sort a detached copy of each live list,
    # feed the captured values to lazy items(), and reject direct live-list rows.
    for name, prop in (("recentItems", "recent"), ("favoriteItems", "favorites")):
        declaration = (
            rf"(?m)^[ \t]*val[ \t]+{name}\s*=\s*sortPlaylist\s*\("
            rf"\s*(?:songs\s*=\s*)?user\s*\.\s*{prop}\s*\.\s*toList"
            r"\s*\(\s*\)\s*(?=[,)])"
        )
        rows = rf"\bitems\s*\(\s*(?:items\s*=\s*)?{name}\s*,"
        if not re.search(declaration, ui) or not re.search(rows, ui):
            return False
    live_rows = r"\bitems\s*\(\s*(?:items\s*=\s*)?user\s*\.\s*(?:recent|favorites)\s*(?=[,)])"
    return not re.search(live_rows, ui)


def old_check(ui):
    return (
        all(x in ui for x in [
            "val recentItems = sortPlaylist(user.recent.toList()",
            "val favoriteItems = sortPlaylist(user.favorites.toList()",
            "items(recentItems,", "items(favoriteItems,"
        ])
        and "items(user.recent," not in ui
        and "items(user.favorites," not in ui
    )

def diagnostics(ui):
    print("Relevant Screens.kt lines:")
    for i, line in enumerate(ui.splitlines(), 1):
        if re.search(r"\b(?:recentItems|favoriteItems)\b|user\.(?:recent|favorites)|sortPlaylist", line):
            print(f"{i}: {line.strip()}")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", nargs="?", default=".", help="NLmusic project root")
    parser.add_argument("--apply", action="store_true", help="apply the narrow test-only repair")
    args = parser.parse_args()
    root = Path(args.root).resolve()
    ui_path = root / "app/src/main/java/com/apple/android/music/Screens.kt"
    test = root / "tests/check_actions25_targeted.py"
    if not ui_path.is_file() or not test.is_file():
        print("STOP: project files not found. Run from the current NLmusic repository.", file=sys.stderr)
        return 2

    ui = ui_path.read_text(encoding="utf-8")
    original_bytes = test.read_bytes()
    original = original_bytes.decode("utf-8")
    newline = "\r\n" if "\r\n" in original else "\n"
    normalized = original.replace("\r\n", "\n")
    print("Original assertion:", "PASS" if old_check(ui) else "FAIL")
    print("Whitespace-tolerant assertion:", "PASS" if same_immutable_mine_snapshots(ui) else "FAIL")
    if not same_immutable_mine_snapshots(ui):
        diagnostics(ui)
        print("STOP: safety contract cannot be verified. No files modified. Inspect the actual Kotlin source.")
        return 2
    if old_check(ui):
        print("No repair needed for this source. No files modified.")
        return 0
    if normalized.count(OLD_LINE) != 1 or normalized.count("\nchecks = {") != 1 or "def same_immutable_mine_snapshots(" in normalized:
        print("STOP: test differs from the expected historical assertion. No files modified.")
        return 2

    updated = normalized.replace(OLD_LINE, NEW_LINE, 1).replace(
        "\nchecks = {", "\n" + HELPER + "\nchecks = {", 1
    )
    compile(updated, str(test), "exec")
    if not args.apply:
        print("Formatting/named-argument-compatible repair available. No files modified.")
        print("Run the same command with --apply to update only tests/check_actions25_targeted.py.")
        return 0

    try:
        test.write_bytes(updated.replace("\n", newline).encode("utf-8"))
        result = subprocess.run([sys.executable, "-S", str(test)], cwd=root)
        if result.returncode:
            test.write_bytes(original_bytes)
            print("STOP: regression checks failed. Test file restored.", file=sys.stderr)
            return result.returncode
    except BaseException:
        test.write_bytes(original_bytes)
        raise
    print("Updated only tests/check_actions25_targeted.py. All Python source assertions passed.")
    print("Next: bash tests/check_actions25_targeted.sh")
    return 0

if __name__ == "__main__":
    sys.exit(main())
