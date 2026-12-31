#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out="$(mktemp -d "$PWD/.test-737.XXXXXXXX")"
trap 'rm -rf "$out"' EXIT
src=app/src/main/java/com/apple/android/music
if command -v javac >/dev/null; then
    javac -d "$out" "$src/LxHttpPolicy.java" "$src/MediaTransferPolicy.java" tests/Release737HttpSelfTest.java
    java -cp "$out" com.apple.android.music.Release737HttpSelfTest
else
    python3 - "$out" <<'PYJAVA'
from pathlib import Path
import sys
p=Path("app/src/main/java/com/apple/android/music")
files=[Path("tests/Release737HttpSelfTest.java"),p/"LxHttpPolicy.java",p/"MediaTransferPolicy.java"]
texts=[f.read_text().splitlines() for f in files]
imports=list(dict.fromkeys(line for t in texts for line in t if line.startswith("import ")))
body=["\n".join(line for line in t if not line.startswith(("package ","import "))) for t in texts]
Path(sys.argv[1],"Release737HttpSelfTest.java").write_text("package com.apple.android.music;\n"+"\n".join(imports)+"\n"+"\n".join(body))
PYJAVA
    java "$out/Release737HttpSelfTest.java"
fi
node tests/check_737_bridge.js
