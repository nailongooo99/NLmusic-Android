#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
javac -encoding UTF-8 -d "$tmp" \
  app/src/main/java/com/apple/android/music/KugouExtraMatchPolicy.java \
  app/src/main/java/com/apple/android/music/PlayerDockPolicy.java \
  tests/Build67ExtraDockSelfTest.java
java -cp "$tmp" com.apple.android.music.Build67ExtraDockSelfTest
python3 -S tests/check_build67_targeted.py
