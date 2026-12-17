#!/usr/bin/env bash
# 构建、校验并暂存签名后的 APK。只在受信任的发行环境中使用。
set -euo pipefail
umask 077
cd "$(dirname "${BASH_SOURCE[0]}")/.."

# 先清理旧的发行暂存目录，任何失败都不应留下可误发布的旧 APK。
rm -rf build/github-release
for name in ANDROID_KEYSTORE_BASE64 ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS \
    ANDROID_KEY_PASSWORD ANDROID_SIGNING_CERT_SHA256; do
    if [[ -z "${!name:-}" ]]; then
        echo "::error::Missing release signing setting: $name" >&2
        exit 1
    fi
done
expected="$(printf '%s' "$ANDROID_SIGNING_CERT_SHA256" | tr -d '[:space:]:' | tr '[:upper:]' '[:lower:]')"
if [[ ! "$expected" =~ ^[0-9a-f]{64}$ ]]; then
    echo "::error::ANDROID_SIGNING_CERT_SHA256 must be a SHA-256 certificate fingerprint." >&2
    exit 1
fi
sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$sdk_root" ]]; then
    echo "::error::Android SDK path is missing." >&2
    exit 1
fi
apksigner="$sdk_root/build-tools/36.0.0/apksigner"
if [[ ! -x "$apksigner" ]]; then
    echo "::error::Install Android SDK Build-Tools 36.0.0." >&2
    exit 1
fi

# 密钥库只在 Runner 临时目录存在。无论成功或失败，都执行清理。
signing_dir="$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/nailong-signing.XXXXXXXX")"
monitor_pid=""
cleanup() {
    # Signing material is removed first, including on signal/error exits.
    rm -rf -- "$signing_dir"
    if [[ -n "$monitor_pid" ]]; then
        kill -TERM "$monitor_pid" 2>/dev/null || true
        wait "$monitor_pid" || true
    fi
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
export ANDROID_KEYSTORE_FILE="$signing_dir/release.keystore"
export ANDROID_REQUIRE_RELEASE_SIGNING=true
printf '%s' "$ANDROID_KEYSTORE_BASE64" | base64 --decode > "$ANDROID_KEYSTORE_FILE"
unset ANDROID_KEYSTORE_BASE64
test -s "$ANDROID_KEYSTORE_FILE"

# 构建前先校验原证书，而不是仅判断别名或密码是否正确。
# -storepass:env 避免将密码放入命令行参数。
keystore_digest="$(keytool -exportcert -keystore "$ANDROID_KEYSTORE_FILE" \
    -alias "$ANDROID_KEY_ALIAS" -storepass:env ANDROID_KEYSTORE_PASSWORD \
    | sha256sum | awk '{print $1}')"
if [[ "$keystore_digest" != "$expected" ]]; then
    echo "::error::Keystore certificate does not match the configured original certificate." >&2
    exit 1
fi

# 禁止缓存签名配置；清除旧 APK/mapping，确保本次产物来自真实构建。
rm -rf app/build/outputs/apk/release app/build/outputs/mapping/release
# Opt-in CI diagnostics: the monitor receives no signing environment, never reads
# process arguments or Gradle logs, and is stopped by the existing exit trap.
if [[ "${NLMUSIC_RELEASE_DIAGNOSTICS:-0}" == 1 ]]; then
    env -i PATH="$PATH" python3 -u scripts/release_resource_monitor.py \
        --phase signed-build --output build/release-diagnostics/resources.jsonl &
    monitor_pid=$!
fi
# Bound simultaneous Gradle tasks during signed Release; keep all verification tasks.
bash ./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease \
    --console=plain --no-daemon --no-build-cache --no-configuration-cache --max-workers=2

# 构建后立即删除密钥及其密码；接下来的验签不需要私钥。
rm -rf -- "$signing_dir"
unset ANDROID_KEYSTORE_FILE ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS ANDROID_KEY_PASSWORD
test -s app/build/outputs/mapping/release/mapping.txt || {
    echo "::error::R8 release mapping.txt was not generated." >&2
    exit 1
}

# 使用 AGP 实际产物元数据，而不是 README 的历史版本或文件名猜测。
# 标签必须与 APK 的 versionName 一致；非标签手动构建仅供下载测试。
metadata="$(python3 -S - <<'PY'
import json
import os
import re
from pathlib import Path

output = Path("app/build/outputs/apk/release")
data = json.loads((output / "output-metadata.json").read_text(encoding="utf-8"))
if data.get("applicationId") != "com.apple.android.music" or data.get("variantName") != "release":
    raise SystemExit("Unexpected APK applicationId or variantName")
elements = data.get("elements", [])
if len(elements) != 1:
    raise SystemExit("Expected exactly one universal APK; no implicit ABI splitting")
item = elements[0]
version = item.get("versionName")
code = item.get("versionCode")
filename = item.get("outputFile")
if not isinstance(version, str) or not re.fullmatch(r"[0-9][0-9A-Za-z._+-]*", version):
    raise SystemExit("Invalid APK versionName")
if type(code) is not int or code < 1:
    raise SystemExit("Invalid APK versionCode")
if not isinstance(filename, str) or not re.fullmatch(r"[A-Za-z0-9._-]+\.apk", filename):
    raise SystemExit("Invalid APK filename")
apk = output / filename
if not apk.is_file() or apk.is_symlink():
    raise SystemExit("APK file is missing or not a regular file")
if os.environ.get("GITHUB_REF_TYPE") == "tag" and os.environ.get("GITHUB_REF_NAME") != "v" + version:
    raise SystemExit("Release tag must equal v" + version)
print(apk)
print(version)
PY
)"
mapfile -t details <<< "$metadata"
apk="${details[0]}"
version="${details[1]}"

# 验证安装包本身的签名，确认唯一签名者仍为用户配置的原证书。
signature_report="$("$apksigner" verify --verbose --print-certs "$apk")"
printf '%s\n' "$signature_report"
actual="$(printf '%s\n' "$signature_report" \
    | awk '/^Signer #[0-9]+ certificate SHA-256 digest:/ {print $NF}' \
    | tr '[:upper:]' '[:lower:]')"
if [[ "$actual" != "$expected" ]]; then
    echo "::error::APK signer fingerprint is missing, ambiguous, or different." >&2
    exit 1
fi

# 只交付已通过校验的 APK 和校验和；不打包签名文件。
mkdir -p build/github-release
release_name="NailongMusic-v${version}.apk"
cp -- "$apk" "build/github-release/$release_name"
(cd build/github-release && sha256sum "$release_name" > SHA256SUMS.txt)
echo "Verified signed Release APK: build/github-release/$release_name"
