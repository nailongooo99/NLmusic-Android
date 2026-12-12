#!/usr/bin/env bash
set -euo pipefail
PACKAGE=com.apple.android.music
OUT="${1:-build/ui-profile}"
mkdir -p "$OUT"
command -v adb >/dev/null || { echo "Install Android platform-tools and connect a device first."; exit 1; }
adb get-state >/dev/null
adb shell pm path "$PACKAGE" | grep -q package: || { echo "Install NLmusic on the device first."; exit 1; }
for style in coloros ios; do
    for page in home brush mine settings; do
        echo "Open NLmusic: $style style, $page page. Press Enter to reset counters."
        read -r
        adb shell dumpsys gfxinfo "$PACKAGE" reset >/dev/null
        echo "Scroll the page normally and rapidly for about 20 seconds. Press Enter when finished."
        read -r
        adb shell dumpsys gfxinfo "$PACKAGE" framestats > "$OUT/$style-$page-frames.txt"
        adb shell dumpsys meminfo "$PACKAGE" > "$OUT/$style-$page-memory.txt"
    done
done
echo "Frame statistics and memory snapshots saved in $OUT"
