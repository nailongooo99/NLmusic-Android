#!/usr/bin/env bash
# Test the real minified APK with an emulator before Debug instrumentation.
# Never publish this locally/debug-signed test APK.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
pkg=com.apple.android.music
apk="$(find app/build/outputs/apk/release -maxdepth 1 -type f -name '*.apk' -print -quit)"
test -n "$apk"
adb install -r "$apk"
trap 'adb uninstall "$pkg" >/dev/null 2>&1 || true' EXIT
adb logcat -c
adb shell am start -W -n "$pkg/.MainActivity"
sleep 8
mkdir -p app/build/reports/release-startup
adb logcat -d -v threadtime > app/build/reports/release-startup/logcat.txt
adb shell pidof "$pkg" | grep -Eq '[0-9]+'
if grep -E 'FATAL EXCEPTION|java.lang.VerifyError' app/build/reports/release-startup/logcat.txt |
    grep -q 'VerifyError'; then
    echo "Release verifier failure detected" >&2; exit 1
fi
