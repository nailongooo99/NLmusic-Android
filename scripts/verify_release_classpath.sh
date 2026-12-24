#!/usr/bin/env bash
# Build62: preflight without signing secrets; retry only known Compose plugin resolution failures.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
log="$(mktemp)"
trap 'rm -f -- "$log"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
for attempt in 1 2 3; do
    args=(:app:verifyMaterialKolorReleaseClasspath --console=plain --no-configuration-cache)
    if (( attempt > 1 )); then
        args+=(--refresh-dependencies)
    fi
    echo "Release classpath preflight (attempt $attempt/3)"
    if bash ./gradlew "${args[@]}" 2>&1 | tee "$log"; then
        exit 0
    else
        status=$?
    fi
    # Keep deterministic errors fatal, including the existing ABI/classpath check.
    # Both Gradle's original marker and the direct implementation can be reported.
    if (( attempt == 3 )) || ! grep -Eq 'org\.jetbrains\.kotlin\.plugin\.compose|org\.jetbrains\.kotlin:compose-compiler-gradle-plugin' "$log" || ! grep -Eiq 'was not found|could not (resolve|find|GET|HEAD)|could not download' "$log"; then
        exit "$status"
    fi
    echo "Compose plugin resolution failed; refreshing dependency metadata in $((attempt * 10))s."
    sleep "$((attempt * 10))"
done
