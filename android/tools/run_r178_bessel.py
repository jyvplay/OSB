#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Compile the real module closure and differentially execute the public formula API.

Host only; not Gradle, JUnit, Android, exhaustive correctness or performance acceptance.
Requires the preinstalled host tool cache and mpmath==1.3.0 (BSD-3-Clause, host only).
Example from android/: PYTHONPATH=../.cache/r178/python:tools python3 tools/run_r178_bessel.py --report docs/verification/r178/bessel.json
Optional --legacy-report inventories *existing* R120–R140 corpus disagreements separately;
that mode exits nonzero on any disagreement, and does NOT bless their expected values.
"""
import argparse
import base64
import hashlib
import json
import math
import os
from pathlib import Path
import random
import subprocess
import tempfile
import time
from collections import Counter
from bootstrap_host_tools import environment

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / 'format/ooxml/src/main/kotlin/dev/fusion/ooxml/FormulaEval.kt'
PROBE = ROOT / 'testing/src/r178/kotlin/dev/fusion/testing/R178FormulaProbe.kt'


def vectors():
    rows = []
    for name in ['BESSELK', 'BESSELY']:
        for x in [1e-300, 1e-100, 1e-10, .1, .5, 1, 1.001, 2, 7.999, 8, 8.001, 10, 11, 20, 31.999, 32, 32.001, 50, 100, 500, 745, 1000, 1e6, 1e12]:
            for n in [0, 1, 2, 3, 5, 20, 100]:
                rows.append((name, x, n))
    rng = random.Random(178)
    for _ in range(300):
        rows.append((rng.choice(['BESSELK', 'BESSELY']), 10 ** rng.uniform(-3, 3), rng.randrange(50)))
    for name in ['BESSELK', 'BESSELY']:
        for x in [1., 8., 32., 500., 600., 745., 746., 1000.]:
            for n in [100, 500, 1000]:
                rows.append((name, x, n))
    return rows


def legacy(java):
    rows = []
    for path in sorted((ROOT / 'format/ooxml/src/test/resources').glob('r1*/*.tsv')):
        if path.parent.name < 'r120':
            continue
        for line in path.read_text().splitlines()[1:]:
            cols = line.split('\t')
            if len(cols) == 3:
                rows.append((path.parent.name, *cols))
    p = subprocess.run(java + ['--encoded'], input=''.join(f'={name}({args})\n' for _, name, args, _ in rows), text=True, capture_output=True, check=True, timeout=60)
    failed = []
    counts, matched = Counter(), Counter()
    for row, raw in zip(rows, p.stdout.splitlines(), strict=True):
        round_id, name, args, want = row
        counts[round_id] += 1
        got = base64.b64decode(raw[2:]).decode() if raw.startswith('S:') else raw
        try:
            ok = abs(float(got) - float(want)) <= 1e-12 * max(1, abs(float(want)))
        except ValueError:
            ok = got == want
        if ok:
            matched[round_id] += 1
        else:
            failed.append({'round': round_id, 'formula': f'={name}({args})', 'legacy_expected': want, 'actual': got})
    return {'scope': 'Legacy scalar/top-left corpus CONSISTENCY audit, not independent accuracy or full JUnit. Text/array/type contracts need their own tests. Disagreements are unresolved, never acceptance.', 'rows': len(rows), 'counts': dict(counts), 'matched': dict(matched), 'disagreements': failed}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--report', type=Path, required=True)
    parser.add_argument('--legacy-report', type=Path)
    args = parser.parse_args()
    import mpmath as mp
    if mp.__version__ != '1.3.0':
        parser.error('Expected independent mpmath==1.3.0; no silent oracle substitution')
    mp.mp.dps = 70
    cache = Path.home() / '.cache/fusion-host-r23'
    env = environment(cache)
    if not Path(env['KOTLINC']).is_file():
        parser.error('Host Kotlin compiler unavailable; no execution inferred')
    rows = vectors()
    failures = []
    finite = overflow = 0
    max_relative = 0.
    with tempfile.TemporaryDirectory(prefix='r178-bessel-') as temp:
        sources = sorted((ROOT / 'format/archive/src/main').rglob('*.kt')) + sorted((ROOT / 'format/ooxml/src/main').rglob('*.kt'))
        required_closure = {'FormulaEval.kt', 'NumberFormatRender.kt', 'NumFmtSections.kt'}
        if not required_closure <= {path.name for path in sources}:
            raise AssertionError('Missing formula renderer closure')
        compile_result = subprocess.run([env['KOTLINC'], '-jvm-target', '17', '-Werror', '-d', temp, *map(str, sources), str(PROBE)], env=env, text=True, capture_output=True, timeout=180)
        if compile_result.returncode:
            raise RuntimeError(compile_result.stdout + compile_result.stderr)
        java = [str(Path(env['JAVA_HOME']) / 'bin/java'), '-cp', temp + os.pathsep + str(cache / 'node_modules/kotlin-compiler/lib/kotlin-stdlib.jar'), 'dev.fusion.testing.R178FormulaProbe']
        refusals = [f'={name}({values})' for name in ['BESSELK', 'BESSELY'] for values in ['0,0', '-1,0', '1,-0.5', '1,1001', '1,2147483647', '1e-301,0', '1e13,0']]
        start = time.monotonic()
        p = subprocess.run(java, input=''.join(f'={name}({x},{n})\n' for name, x, n in rows) + '\n'.join(refusals) + '\n', text=True, capture_output=True, check=True, timeout=60)
        seconds = time.monotonic() - start
        output = p.stdout.splitlines()
        if len(output) != len(rows) + len(refusals):
            raise AssertionError('Missing/extra real product results')
        for row, raw in zip(rows, output[:len(rows)], strict=True):
            name, x, n = row
            # A convergence exception aborts this run; it is NOT silently skipped.
            want = float((mp.besselk if name == 'BESSELK' else mp.bessely)(n, mp.mpf(x)))
            if not math.isfinite(want):
                overflow += 1
                if raw != '#NUM!':
                    failures.append([row, raw, '#NUM!'])
                continue
            finite += 1
            if raw.startswith('#'):
                failures.append([row, raw, want])
                continue
            got = float(raw)
            relative = abs(got - want) / max(abs(want), 1e-290)
            max_relative = max(max_relative, relative)
            if not math.isfinite(got) or abs(got - want) > max(2e-12 * abs(want), 2e-13 if name == 'BESSELY' else 1e-290):
                failures.append([row, got, want, relative])
        for formula, raw in zip(refusals, output[len(rows):], strict=True):
            if raw != '#NUM!':
                failures.append([formula, raw, '#NUM!'])
        result = {'scope': 'Actual host public FormulaEval execution against mpmath(70 decimal digits); finite sample, not a universal error bound or Android/JUnit result', 'source_sha256': hashlib.sha256(SOURCE.read_bytes()).hexdigest(), 'probe_sha256': hashlib.sha256(PROBE.read_bytes()).hexdigest(), 'compiler_sources': len(sources), 'compiler_warnings': compile_result.stderr, 'numeric_probes': len(rows), 'distinct_numeric_probes': len(set(rows)), 'finite_references': finite, 'overflow_refusals': overflow, 'resource_domain_refusals': len(refusals), 'max_relative_error_with_1e_290_floor': max_relative, 'product_jvm_seconds_not_benchmark': seconds, 'failures': failures}
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(json.dumps(result, indent=2) + '\n')
        print(json.dumps(result, indent=2))
        if args.legacy_report:
            audit = legacy(java)
            audit['source_sha256'] = result['source_sha256']
            args.legacy_report.parent.mkdir(parents=True, exist_ok=True)
            args.legacy_report.write_text(json.dumps(audit, indent=2) + '\n')
            print('Legacy consistency disagreements:', len(audit['disagreements']), '/', audit['rows'])
            if audit['disagreements']:
                return 1
    return int(bool(failures))


if __name__ == '__main__':
    raise SystemExit(main())
