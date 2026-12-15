#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
javac -encoding UTF-8 -d "$work" app/src/main/java/com/apple/android/music/Release32FeaturePolicy.java tests/Release32FeatureSelfTest.java
java -cp "$work" com.apple.android.music.Release32FeatureSelfTest
python3 -S tests/check_release32_targeted.py
