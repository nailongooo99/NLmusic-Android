#!/usr/bin/env python3
"""Offline policy tests for Build62; simulated Gradle failures, not actual repositories."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
settings = (root / 'settings.gradle.kts').read_text()
plugin = settings.split('\ndependencyResolutionManagement {', 1)[0]
assert 'requested.id.id == "org.jetbrains.kotlin.plugin.compose" && version != null' in plugin
assert 'useModule("org.jetbrains.kotlin:compose-compiler-gradle-plugin:$version")' in plugin
assert 'excludeGroup("org.jetbrains.kotlin")' in plugin and 'mavenCentral()' in plugin and 'gradlePluginPortal()' in plugin
assert 'id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false' in (root / 'build.gradle.kts').read_text()
assert "partition('\\ndependencyResolutionManagement {')" in (root / 'scripts/verify_consumer.py').read_text()
assert all('run: bash scripts/verify_release_classpath.sh' in (root / f'.github/workflows/{name}.yml').read_text() for name in ('build', 'release'))
assert 'android.enableR8.fullMode=true' in (root / 'gradle.properties').read_text()
assert '-dontwarn android.os.ServiceManager' in (root / 'app/proguard-rules.pro').read_text()
print('PASS retained compiler version, scoped official resolution, preflight hooks, previous R8 fix')
script = root / 'scripts/verify_release_classpath.sh'
subprocess.run(['bash', '-n', str(script)], check=True)

stub = '''#!/usr/bin/env bash
set -eu
printf '%s\\n' "$*" >> calls
n=$(wc -l < calls)
if [[ "$SCENARIO" == unrelated ]]; then
    echo 'MaterialKolor ABI mismatch'
    exit 19
fi
if [[ "$SCENARIO" == deterministic ]]; then
    echo 'org.jetbrains.kotlin.plugin.compose configuration is invalid'
    exit 21
fi
if [[ "$SCENARIO" == persistent ]]; then
    echo "Plugin [id: 'org.jetbrains.kotlin.plugin.compose', version: '2.4.21'] was not found"
    exit 27
fi
if [[ "$SCENARIO" == marker && "$n" == 1 ]]; then
    echo "Plugin [id: 'org.jetbrains.kotlin.plugin.compose', version: '2.4.21'] was not found"
    exit 17
fi
if [[ "$SCENARIO" == module && "$n" -le 2 ]]; then
    echo 'Could not resolve org.jetbrains.kotlin:compose-compiler-gradle-plugin:2.4.21.'
    exit 18
fi
exit 0
'''
with tempfile.TemporaryDirectory(prefix='nlmusic-preflight-test-') as tmp:
    temp = Path(tmp)
    for case, count, status in [('success', 1, 0), ('marker', 2, 0), ('module', 3, 0), ('persistent', 3, 27), ('unrelated', 1, 19), ('deterministic', 1, 21)]:
        project = temp / case
        (project / 'scripts').mkdir(parents=True)
        shutil.copyfile(script, project / 'scripts/verify_release_classpath.sh')
        (project / 'gradlew').write_text(stub)
        (project / 'sleep').write_text('#!/bin/sh\nexit 0\n')
        (project / 'sleep').chmod(0o700)
        log = subprocess.run(['bash', 'scripts/verify_release_classpath.sh'], cwd=project,
                             env={**os.environ, 'SCENARIO': case, 'PATH': str(project) + os.pathsep + os.environ['PATH']},
                             capture_output=True, text=True, timeout=15)
        assert log.returncode == status, (case, log.returncode, log.stdout, log.stderr)
        calls = (project / 'calls').read_text().splitlines()
        assert len(calls) == count, (case, calls)
        base = ':app:verifyMaterialKolorReleaseClasspath --console=plain --no-configuration-cache'
        assert calls[0] == base and all(call == base + ' --refresh-dependencies' for call in calls[1:]), (case, calls)
        print('PASS', case, 'attempts=', count, 'exit=', status)
print('6 simulated preflight cases passed; actual Gradle resolution requires CI.')
