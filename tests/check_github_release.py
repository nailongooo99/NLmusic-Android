#!/usr/bin/env python3
"""Offline regression tests for the release orchestration, not an Android APK build.

Uses a throwaway Java keystore plus mocked Gradle/apksigner. Requires Linux,
Bash, JDK keytool and Python 3. No actual app signing key or network is used.
"""
import base64
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "scripts/build_signed_release.sh"
GRADLE_STUB = """#!/usr/bin/env bash
set -eu
test "$ANDROID_REQUIRE_RELEASE_SIGNING" = true
test -s "$ANDROID_KEYSTORE_FILE"
test -n "$ANDROID_KEYSTORE_PASSWORD"
test -n "$ANDROID_KEY_ALIAS"
test -n "$ANDROID_KEY_PASSWORD"
test -z "${ANDROID_KEYSTORE_BASE64:-}"
test "$*" = ":app:testReleaseUnitTest :app:lintRelease :app:assembleRelease --console=plain --no-daemon --no-build-cache --no-configuration-cache"
touch gradle-ran
if [[ "${TEST_GRADLE_FAIL:-0}" == 1 ]]; then exit 4; fi
mkdir -p app/build/outputs/apk/release app/build/outputs/mapping/release
printf 'mock-apk' > app/build/outputs/apk/release/app-release.apk
printf '{"applicationId":"%s","variantName":"release","elements":[{"versionName":"3.4","versionCode":7,"outputFile":"app-release.apk"}]}' "${TEST_APPLICATION_ID:-com.apple.android.music}" > app/build/outputs/apk/release/output-metadata.json
if [[ "${TEST_MAPPING_MISSING:-0}" != 1 ]]; then
  printf 'mock-r8-mapping' > app/build/outputs/mapping/release/mapping.txt
fi
"""
APKSIGNER_STUB = """#!/usr/bin/env bash
set -eu
test "$1 $2 $3" = "verify --verbose --print-certs"
test -f "$4"
test -z "${ANDROID_KEYSTORE_FILE:-}"
test -z "${ANDROID_KEYSTORE_PASSWORD:-}"
test -z "${ANDROID_KEY_PASSWORD:-}"
test -z "$(find "$RUNNER_TEMP" -mindepth 1 -maxdepth 1 -print -quit)"
if [[ "${TEST_APKSIGNER_FAIL:-0}" == 1 ]]; then exit 5; fi
printf 'Verifies\\nSigner #1 certificate SHA-256 digest: %s\\n' "$TEST_APK_FINGERPRINT"
if [[ "${TEST_EXTRA_SIGNER:-0}" == 1 ]]; then
  printf 'Signer #2 certificate SHA-256 digest: %s\\n' "$TEST_APK_FINGERPRINT"
fi
"""

def run_tests():
    subprocess.run(["bash", "-n", str(SCRIPT)], check=True)
    with tempfile.TemporaryDirectory(prefix="nailong-release-test-") as tmp:
        temp = Path(tmp)
        # This key is disposable, not a user's signing key. It is never
        # copied into the project or artifacts.
        store = temp / "test-only.jks"
        password = "test-only-password"
        subprocess.run([
            "keytool", "-genkeypair", "-keystore", str(store), "-storetype", "JKS",
            "-alias", "androiddebugkey", "-keyalg", "RSA", "-keysize", "2048",
            "-dname", "CN=Disposable offline regression test", "-validity", "1",
            "-storepass", password, "-keypass", password,
        ], check=True, capture_output=True)
        der = subprocess.run([
            "keytool", "-exportcert", "-keystore", str(store), "-alias", "androiddebugkey",
            "-storepass", password,
        ], check=True, capture_output=True).stdout
        digest = hashlib.sha256(der).hexdigest()
        encoded = base64.b64encode(store.read_bytes()).decode("ascii")
        tests = [
            ("valid_tag", {}, True, True),
            ("valid_manual_branch", {"GITHUB_REF_TYPE": "branch", "GITHUB_REF_NAME": "main"}, True, True),
            ("colon_uppercase_fingerprint", {"ANDROID_SIGNING_CERT_SHA256": ":".join(digest[i:i+2].upper() for i in range(0,64,2))}, True, True),
            ("missing_secret", {"ANDROID_KEYSTORE_BASE64": ""}, False, False),
            ("malformed_base64", {"ANDROID_KEYSTORE_BASE64": "not valid base64!"}, False, False),
            ("missing_fingerprint", {"ANDROID_SIGNING_CERT_SHA256": ""}, False, False),
            ("malformed_fingerprint", {"ANDROID_SIGNING_CERT_SHA256": "abc"}, False, False),
            ("wrong_original_certificate", {"ANDROID_SIGNING_CERT_SHA256": "0"*64}, False, False),
            ("wrong_keystore_password", {"ANDROID_KEYSTORE_PASSWORD": "bad-password"}, False, False),
            ("wrong_alias", {"ANDROID_KEY_ALIAS": "incorrect"}, False, False),
            ("gradle_failed", {"TEST_GRADLE_FAIL": "1"}, False, True),
            ("missing_r8_mapping", {"TEST_MAPPING_MISSING": "1"}, False, True),
            ("wrong_application_id", {"TEST_APPLICATION_ID": "example.wrong"}, False, True),
            ("wrong_tag", {"GITHUB_REF_NAME": "v3.5"}, False, True),
            ("apk_verification_failure", {"TEST_APKSIGNER_FAIL": "1"}, False, True),
            ("wrong_apk_certificate", {"TEST_APK_FINGERPRINT": "0"*64}, False, True),
            ("extra_apk_signer", {"TEST_EXTRA_SIGNER": "1"}, False, True),
        ]
        for name, overrides, success, gradle_ran in tests:
            project = temp / name
            (project / "scripts").mkdir(parents=True)
            shutil.copyfile(SCRIPT, project / "scripts/build_signed_release.sh")
            (project / "gradlew").write_text(GRADLE_STUB)
            signer = project / "sdk/build-tools/36.0.0/apksigner"
            signer.parent.mkdir(parents=True)
            signer.write_text(APKSIGNER_STUB)
            signer.chmod(0o700)
            runner = project / "runner"
            runner.mkdir()
            # Simulate a previous successful build; all failures must clear it.
            stale = project / "build/github-release"
            stale.mkdir(parents=True)
            (stale / "stale.apk").write_text("stale")
            env = dict(os.environ)
            env.update({
                "ANDROID_HOME": str(project / "sdk"),
                "RUNNER_TEMP": str(runner),
                "ANDROID_KEYSTORE_BASE64": encoded,
                "ANDROID_KEYSTORE_PASSWORD": password,
                "ANDROID_KEY_ALIAS": "androiddebugkey",
                "ANDROID_KEY_PASSWORD": password,
                "ANDROID_SIGNING_CERT_SHA256": digest,
                "TEST_APK_FINGERPRINT": digest,
                "GITHUB_REF_TYPE": "tag",
                "GITHUB_REF_NAME": "v3.4",
            })
            env.update(overrides)
            run = subprocess.run(["bash", str(project / "scripts/build_signed_release.sh")],
                                 cwd=project, env=env, capture_output=True, text=True)
            assert (run.returncode == 0) == success, (name, run.stdout, run.stderr)
            assert (project / "gradle-ran").exists() == gradle_ran, name
            assert not list(runner.iterdir()), f"Temporary key remains: {name}"
            assert encoded not in run.stdout + run.stderr, f"Base64 exposed: {name}"
            assert password not in run.stdout + run.stderr, f"Password exposed: {name}"
            if success:
                assert {p.name for p in stale.iterdir()} == {"NailongMusic-v3.4.apk", "SHA256SUMS.txt"}
                apk = stale / "NailongMusic-v3.4.apk"
                expected_line = hashlib.sha256(apk.read_bytes()).hexdigest() + "  " + apk.name
                assert (stale / "SHA256SUMS.txt").read_text().strip() == expected_line
            else:
                assert not stale.exists(), f"Stale output could be published: {name}"
            print("PASS", name)
        print(f"{len(tests)} offline release orchestration cases passed (mocked Gradle/apksigner).")

if __name__ == "__main__":
    run_tests()
