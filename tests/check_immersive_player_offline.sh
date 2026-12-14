#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
kotlinc app/src/main/java/com/apple/android/music/player/immersive/ImmersiveArtworkPolicy.kt tests/ImmersiveArtworkPolicyTest.kt -include-runtime -d "$tmp/check.jar"
java -jar "$tmp/check.jar"
python3 tests/check_immersive_player_integration.py
