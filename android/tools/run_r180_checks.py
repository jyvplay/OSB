#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Strict actual R180 host acceptance. No installation and no skips; not Android/JUnit."""
import json
from pathlib import Path
import unittest
import test_r180_system as system
import test_r180_integrity as integrity


def main():
    env=system.environment(system.CACHE)
    if not all(p.is_file() for p in [Path(env['KOTLINC']),Path(env['JAVA_HOME'])/'bin/java']):
        raise SystemExit('Missing pinned compiler/JRE: explicitly run bootstrap_host_tools.py install')
    if system.mp is None or system.mp.__version__!='1.3.0' or system.openpyxl is None or system.openpyxl.__version__!='3.1.5':
        raise SystemExit('Pinned independent mpmath1.3.0/openpyxl3.1.5 required; explicitly install verifier requirements first')
    suite=unittest.TestSuite(unittest.defaultTestLoader.loadTestsFromModule(m) for m in [system,integrity])
    result=unittest.TextTestRunner(verbosity=2).run(suite)
    report=dict(round='R180',total=result.testsRun,failures=len(result.failures),errors=len(result.errors),skipped=len(result.skipped),
                host_only=True,android=False,accepted=result.wasSuccessful() and not result.skipped)
    print(json.dumps(report,sort_keys=True))
    return 0 if report['accepted'] else 1


if __name__=='__main__':
    raise SystemExit(main())
