#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
javac -encoding UTF-8 -d "$tmp" \
  app/src/main/java/com/apple/android/music/player/immersive/ImmersiveInteractionPolicy.java \
  tests/ImmersiveInteractionPolicyTest.java
java -cp "$tmp" com.apple.android.music.ImmersiveInteractionPolicyTest
python3 -S tests/check_immersive_player_integration.py
