#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
# Java runtime images can include the compiler module without a javac launcher.
if command -v javac >/dev/null 2>&1; then
  compiler=(javac)
else
  compiler=(java -m jdk.compiler/com.sun.tools.javac.Main)
fi
"${compiler[@]}" -d "$tmp" app/src/main/java/com/apple/android/music/DownloadBatchPolicy.java tests/DownloadBatchPolicySelfTest.java
java -cp "$tmp" com.apple.android.music.DownloadBatchPolicySelfTest
python3 -S tests/check_build59_targeted.py
