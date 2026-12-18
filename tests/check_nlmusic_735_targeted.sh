#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
javac -d "$tmp" app/src/main/java/com/apple/android/music/UpdateDeferralPolicy.java tests/UpdateDeferralPolicyTest.java app/src/main/java/com/apple/android/music/SystemMixPcmAccumulator.java tests/SystemMixPcmAccumulatorTest.java
java -cp "$tmp" com.apple.android.music.UpdateDeferralPolicyTest
java -cp "$tmp" com.apple.android.music.SystemMixPcmAccumulatorTest
python3 -S tests/check_nlmusic_735_targeted.py
