#!/usr/bin/env bash
# Check the actual minified release and independent recovery entry, before Debug instrumentation.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
pkg=com.apple.android.music
apk="$(find app/build/outputs/apk/release -maxdepth 1 -type f -name '*.apk' -print -quit)"
test -n "$apk"
adb install -r "$apk"
trap 'adb uninstall "$pkg" >/dev/null 2>&1 || true' EXIT
mkdir -p app/build/reports/release-startup
adb logcat -c
adb shell am start -W -n "$pkg/.RecoveryActivity" --ez history true
sleep 3
adb shell dumpsys activity activities > app/build/reports/release-startup/recovery.txt
grep -E 'mResumedActivity|topResumedActivity|ResumedActivity' app/build/reports/release-startup/recovery.txt | grep -q 'RecoveryActivity'
adb shell am force-stop "$pkg"
adb shell am start -W -n "$pkg/.RecoveryActivity"
sleep 10
adb shell dumpsys activity activities > app/build/reports/release-startup/main.txt
adb logcat -d -v threadtime > app/build/reports/release-startup/logcat.txt
adb shell pidof "$pkg" | grep -Eq '[0-9]+'
grep -E 'mResumedActivity|topResumedActivity|ResumedActivity' app/build/reports/release-startup/main.txt | grep -q 'MainActivity'
if grep -Eq 'java\.lang\.VerifyError|Process: com\.apple\.android\.music, PID:' app/build/reports/release-startup/logcat.txt; then
    echo "Release startup crash or verifier failure detected" >&2; exit 1
fi
