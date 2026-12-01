#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Strict R179 host acceptance: missing dependencies or skipped cases are failure.
Run bootstrap_host_tools.py explicitly first. Never installs tools, claims Android,
or substitutes a source check for execution.
"""
import json
from pathlib import Path
import unittest
import test_r179_system as system
import test_r179_integrity as integrity


def main():
    env = system.environment(system.CACHE)
    required = [Path(env['KOTLINC']), Path(env['JAVA_HOME']) / 'bin/java']
    if any(not p.is_file() for p in required) or system.openpyxl is None:
        raise SystemExit('R179 acceptance refused: explicitly bootstrap pinned host compiler/JRE/openpyxl first')
    if system.openpyxl.__version__ != '3.1.5':
        raise SystemExit('R179 acceptance refused: independent reader must be pinned openpyxl 3.1.5')
    suite = unittest.TestSuite(unittest.defaultTestLoader.loadTestsFromModule(m) for m in [system, integrity])
    result = unittest.TextTestRunner(verbosity=2).run(suite)
    report = dict(round='R179', total=result.testsRun, failures=len(result.failures), errors=len(result.errors),
                  skipped=len(result.skipped), android=False, host_only=True,
                  accepted=result.wasSuccessful() and not result.skipped)
    print(json.dumps(report, sort_keys=True))
    return 0 if report['accepted'] else 1


if __name__ == '__main__':
    raise SystemExit(main())
