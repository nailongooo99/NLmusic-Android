"""Reject unconsumed Kotlin non-local-return markers before Android D8/R8."""
from pathlib import Path
import shutil
import subprocess
import sys

MARKER = b"$$$$$NON_LOCAL_RETURN$$$$$"


def main():
    if len(sys.argv) != 2:
        print("Usage: check_nlmusic_dex_markers.py <compiled Kotlin classes directory>", file=sys.stderr)
        return 2
    root = Path(sys.argv[1])
    classes = sorted(root.rglob("*.class")) if root.is_dir() else []
    if not classes:
        print(f"ERROR: Kotlin output directory has no class files: {root}", file=sys.stderr)
        return 2
    offenders = [p for p in classes if MARKER in p.read_bytes()]
    if not offenders:
        print(f"PASS: {len(classes)} compiled Kotlin classes contain no non-local-return marker.")
        return 0
    print(f"ERROR: {len(offenders)} Kotlin class file(s) contain an unresolved non-local-return marker.", file=sys.stderr)
    javap = shutil.which("javap")
    for p in offenders:
        print(f"DEX MARKER CLASS: {p.relative_to(root).as_posix()}", file=sys.stderr)
        if javap:
            try:
                result = subprocess.run([javap, "-p", "-c", "-l", str(p)], capture_output=True,
                                        text=True, timeout=20, check=False)
            except (OSError, subprocess.TimeoutExpired):
                continue
            lines = result.stdout.splitlines()
            for i, line in enumerate(lines):
                if MARKER.decode("ascii") in line:
                    for item in lines[max(0, i - 3):i + 4]:
                        print(item, file=sys.stderr)
    # Do not hide the failure from CI or try to rewrite invalid bytecode.
    return 1


if __name__ == "__main__":
    sys.exit(main())
