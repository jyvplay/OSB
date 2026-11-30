#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""R177 real host checks, optional real Android API compile and observed-workflow frame.

No dependencies are silently installed. Dedicated CI uses --require-external so a missing
cross-library verifier cannot turn into a green skip. This is not a Gradle/APK/device gate.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import unittest
import test_r177_system as checks
from bootstrap_host_tools import environment

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--require-external', action='store_true')
    parser.add_argument('--android-jar', type=Path)
    parser.add_argument('--artifacts', type=Path)
    args = parser.parse_args()
    if args.require_external and checks.AESGCM is None:
        parser.error('cryptography verifier missing; install tools/r177_verifiers_requirements.txt in ../.cache/r177/python')
    env = environment(Path.home() / '.cache/fusion-host-r23')
    if checks.VERIFIERS.is_dir():
        env['PYTHONPATH'] = str(checks.VERIFIERS) + os.pathsep + env.get('PYTHONPATH', '')
    suite = unittest.defaultTestLoader.loadTestsFromModule(checks)
    result = unittest.TextTestRunner(verbosity=2).run(suite)
    if not result.wasSuccessful():
        return 1
    subprocess.run([sys.executable, str(ROOT / 'tools/run_r73_formula.py')], env=env, cwd=ROOT, check=True, timeout=240)
    if args.artifacts or args.android_jar:
        import tempfile
        with tempfile.TemporaryDirectory(prefix='r177-compile-') as temp:
            sources = checks.R177Execution.backend
            if args.android_jar:
                jar = args.android_jar.resolve()
                if hashlib.sha256(jar.read_bytes()).hexdigest() != '4566663c3876e022b4fa4ced8c8697c4ab1688267f090114fd92d027b32e619b':
                    parser.error('Unexpected API35 compile-only jar SHA256')
                coroutines = Path.home() / '.cache/fusion-host-r23/node_modules/kotlin-compiler/lib/kotlinx-coroutines-core-jvm.jar'
                subprocess.run([env['KOTLINC'], '-jvm-target', '17', '-Werror', '-classpath', str(jar) + os.pathsep + str(coroutines),
                                '-d', str(Path(temp) / 'android'), *[str(p) for p in sources if '/testing/' not in p.as_posix()],
                                str(ROOT / 'feature/backup/src/main/java/dev/fusion/backup/BackupEngine.kt')], env=env, check=True, timeout=120)
                print('R177_ANDROID_ADAPTER_API35_COMPILE_OK not_APK_or_device=true')
                surface = json.loads((ROOT / 'tools/r177_compile_surface.json').read_text())
                all_sources = {p for pattern in surface['roots'] for p in ROOT.glob(pattern)}
                excluded = {ROOT / p for p in surface['excluded']}
                if not excluded <= all_sources:
                    parser.error('Extended source exclusion no longer exists: review the manifest')
                selected = sorted((all_sources - excluded) | {ROOT / p for p in surface['additional']})
                extended_env = dict(env, JAVA_OPTS='-Xmx1024m')
                proc = subprocess.run([env['KOTLINC'], '-jvm-target', '17', '-classpath', str(jar) + os.pathsep + str(coroutines),
                                       '-d', str(Path(temp) / 'extended'), *map(str, selected)],
                                      env=extended_env, text=True, capture_output=True, timeout=240)
                print(proc.stdout + proc.stderr, end='') # Warnings are evidence, not suppressed.
                if proc.returncode:
                    raise RuntimeError('Extended API35 source compile failed')
                print('R177_EXTENDED_API35_COMPILE_OK production_sources=%d excluded_compose=%d warnings=%d not_APK=true' %
                      (len(selected), len(excluded), proc.stderr.count('warning:')))

            if args.artifacts:
                out = args.artifacts.resolve()
                out.mkdir(parents=True, exist_ok=True)
                # New unique directory: never overwrite previous evidence or an existing note fixture.
                import uuid
                work = out / ('run-' + uuid.uuid4().hex)
                work.mkdir()
                subprocess.run([env['KOTLINC'], '-jvm-target', '17', '-Werror', '-include-runtime', '-d', str(Path(temp) / 'frame.jar'),
                                *map(str, sources), str(ROOT / 'testing/src/r177/kotlin/dev/fusion/testing/R177BackupFrame.kt')], env=env, check=True, timeout=120)
                java = str(Path(env['JAVA_HOME']) / 'bin/java')
                subprocess.run([java, '-cp', str(Path(temp) / 'frame.jar'), 'dev.fusion.testing.R177BackupChecks', 'workflow', str(work)], env=env, check=True, timeout=120)
                subprocess.run([java, '-Djava.awt.headless=true', '-cp', str(Path(temp) / 'frame.jar'), 'dev.fusion.testing.R177BackupFrame', str(work)], env=env, check=True, timeout=30)
                print('R177_ARTIFACT_DIRECTORY ' + str(work))
    print('R177_HOST_OK; Android UI/provider/AX acceptance remains unverified')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
