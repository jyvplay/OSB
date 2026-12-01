# SPDX-License-Identifier: Apache-2.0
"""Real public JVM/file/crypto/XLSX tests, not JUnit or Android emulation.
No tools are silently installed. Missing host compiler or independent reader is a skip
in general discovery; run_r179_checks.py refuses missing tools for the acceptance run.
"""
import base64
from decimal import Decimal, localcontext
import hashlib
import json
import math
import os
from pathlib import Path
import random
import struct
import subprocess
import sys
import tempfile
import unittest
from bootstrap_host_tools import environment

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path.home() / '.cache/fusion-host-r23'
sys.path.insert(0, str(CACHE / 'python'))
try:
    import openpyxl
except ImportError:
    openpyxl = None


def phi_reference(token):
    # Independent 100-digit Decimal evaluation; product uses binary64 exp/sqrt.
    # Exact binary64 argument is used, so the oracle checks evaluation, not decimal parsing.
    x = Decimal.from_float(float(token))
    if abs(x) > 40:
        return 0.0
    with localcontext() as ctx:
        ctx.prec = 100
        pi = Decimal('3.141592653589793238462643383279502884197169399375105820974944592307816406286208998628034825342117068')
        return float((-x * x / 2).exp() / (2 * pi).sqrt())


def formula_cases():
    rows = []
    corpus = ROOT / 'format/ooxml/src/test/resources/r122/phi_corpus.tsv'
    for line in corpus.read_text().splitlines()[1:]:
        name, args, expected = line.split('\t')
        rows.append((f'={name}({args})', 'E' if expected.startswith('#') else 'N', expected))
    xs = [-1e300, -40., -38.5, -38., -10., -1., -0., 0., 1., 10., 38., 38.5, 40., 1e300]
    rng = random.Random(179)
    xs += [rng.uniform(-38., 38.) for _ in range(300)]
    for x in xs:
        rows.append((f'=PHI({x!r})', 'N', phi_reference(str(x))))
    edge = [-1e300, -1., -math.ulp(0.), -0., 0., math.ulp(0.), 1., math.nextafter(1., 2.), 1e300]
    for a in edge:
        for b in edge:
            rows.append((f'=DELTA({a!r},{b!r})', 'N', float(a == b)))
            rows.append((f'=GESTEP({a!r},{b!r})', 'N', float(a >= b)))
    for formula, kind, expected in [
        ('=PHI(1/0)', 'E', '#DIV/0!'), ('=DELTA(1/0,0)', 'E', '#DIV/0!'), ('=GESTEP(0,1/0)', 'E', '#DIV/0!'),
        ('=PHI(unknown_name)', 'E', '#NAME?'), ('=PHI("abc")', 'E', '#VALUE!'), ('=DELTA("abc",0)', 'E', '#VALUE!'),
        ('=GESTEP(0,"abc")', 'E', '#VALUE!'), ('=PHI()', 'E', '#VALUE!'), ('=DELTA()', 'E', '#VALUE!'),
        ('=GESTEP()', 'E', '#VALUE!'), ('=DELTA(0,)', 'N', 1.), ('=GESTEP(-1,)', 'N', 0.),
    ]:
        rows.append((formula, kind, expected))
    return rows


class R179Execution(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.env = environment(CACHE)
        if not Path(cls.env['KOTLINC']).is_file():
            raise unittest.SkipTest('No real host compiler; no execution claimed')
        cls.temp = tempfile.TemporaryDirectory(prefix='r179-system-')
        cls.addClassCleanup(cls.temp.cleanup)
        cls.work = Path(cls.temp.name)
        cls.sources = sorted((ROOT / 'format/archive/src/main').rglob('*.kt')) + sorted((ROOT / 'format/ooxml/src/main').rglob('*.kt'))
        cls.sources += [ROOT / p for p in [
            'feature/notes/src/main/kotlin/dev/fusion/notes/NoteFiles.kt', 'feature/notes/src/main/kotlin/dev/fusion/notes/NoteLinks.kt',
            'core/security/src/main/java/dev/fusion/security/PasswordCrypto.kt',
            'feature/backup/src/main/kotlin/dev/fusion/backup/NotesBackupArchive.kt',
            'feature/backup/src/main/kotlin/dev/fusion/backup/NotesBackupService.kt',
            'feature/backup/src/main/kotlin/dev/fusion/backup/BackupComparison.kt',
            'testing/src/r179/kotlin/dev/fusion/testing/R179Checks.kt']]
        result = subprocess.run([cls.env['KOTLINC'], '-jvm-target', '17', '-Werror', '-d', str(cls.work / 'classes'), *map(str, cls.sources)],
                                env=cls.env, text=True, capture_output=True, timeout=180)
        if result.returncode:
            raise AssertionError(result.stdout + result.stderr)
        cls.java = [str(Path(cls.env['JAVA_HOME']) / 'bin/java'), '-Xmx512m', '-cp', str(cls.work / 'classes') + os.pathsep + str(CACHE / 'node_modules/kotlin-compiler/lib/kotlin-stdlib.jar'), 'dev.fusion.testing.R179Checks']
        print(f'R179_JVM_CLOSURE_OK production_sources={len(cls.sources)-1} warnings=0 host_only=true')

    def test_public_formula_references_types_errors_and_limiting_regimes(self):
        cases = formula_cases()
        p = subprocess.run(self.java + ['formula'], input=''.join(f + '\n' for f, _, _ in cases), env=self.env, text=True, capture_output=True, timeout=60, check=True)
        output = p.stdout.splitlines()
        self.assertEqual(len(cases), len(output))
        for (formula, kind, expected), raw in zip(cases, output, strict=True):
            got_kind, value = raw.split('\t')
            self.assertEqual(kind, got_kind, formula + ': ' + raw)
            if kind == 'N':
                got, want = float(value), float(expected)
                self.assertTrue(math.isfinite(got), formula)
                self.assertLessEqual(abs(got - want), max(3e-13 * abs(want), math.ulp(0.)), f'{formula}: actual={got} independent={want}')
            else:
                self.assertEqual(expected, value, formula)
        print(f'R179_FORMULAS_OK cases={len(cases)} independent_Decimal_digits=100 public_API=true android=false')

    def test_real_locked_comparison_partition_and_independent_sha_framing(self):
        p = subprocess.run(self.java + ['comparison', str(self.work / 'comparison')], env=self.env, text=True, capture_output=True, timeout=90, check=True)
        archive = {'identical': 'α exact\n', 'different': 'AAA', 'missing': 'archive only', 'empty': '', 'prefix': 'p' * 5000 + 'A'}
        saved = {'identical': 'α exact\n', 'different': 'BBB', 'new': 'device only', 'empty': '', 'prefix': 'p' * 5000 + 'B'}
        observed = []
        for line in p.stdout.splitlines():
            parts = line.split('\t')
            if parts[0] != 'ENTRY':
                continue
            _, name, status, ab, ah, sb, sh = parts
            a, b = archive.get(name), saved.get(name)
            want = 'DEVICE_ONLY' if a is None else 'ARCHIVE_ONLY' if b is None else 'IDENTICAL' if a == b else 'DIFFERENT'
            self.assertEqual(want, status)
            for text, size, digest in [(a, ab, ah), (b, sb, sh)]:
                self.assertEqual(-1 if text is None else len(text.encode()), int(size))
                self.assertEqual('-' if text is None else hashlib.sha256(text.encode()).hexdigest(), digest)
            observed.append(name)
        self.assertEqual(sorted(set(archive) | set(saved)), observed)
        framed = bytearray(b'fusion-note-comparison-v1\0')
        framed += struct.pack('>I', len(saved))
        for name, text in sorted(saved.items()):
            for value in [name, text]:
                encoded = value.encode()
                framed += struct.pack('>I', len(encoded)) + encoded
        self.assertIn('SNAPSHOT\t' + hashlib.sha256(framed).hexdigest(), p.stdout)
        self.assertIn('R179_COMPARISON_OK assertions=24', p.stdout)
        print(p.stdout.strip())

    @unittest.skipIf(openpyxl is None, 'Independent openpyxl unavailable; no XLSX acceptance claimed')
    def test_guide_admission_recovery_and_real_workbook_with_external_reader(self):
        folder = self.work / 'workbook'
        p = subprocess.run(self.java + ['sheet', str(folder)], env=self.env, text=True, capture_output=True, timeout=60, check=True)
        self.assertIn('R179_SHEET_OK assertions=9', p.stdout)
        file = folder / 'function-guide.xlsx'
        expected = [6, 4, 1, 3, 3, 2, 10, 7, True, True, True, 3, 1.01, 1, -2, 3, 0.3989422804014327, 1, 0]
        with file.open('rb') as stream:
            book = openpyxl.load_workbook(stream, data_only=True)
            try:
                self.assertEqual(['Sheet1'], book.sheetnames)
                actual = [book.active[f'A{i+1}'].value for i in range(19)]
                for want, got in zip(expected, actual, strict=True):
                    self.assertEqual(type(want), type(got)) if isinstance(want, bool) else self.assertNotIsInstance(got, bool)
                    self.assertAlmostEqual(want, got, delta=1e-12)
            finally:
                book.close()
        print('R179_XLSX_OK guide_examples=19 typed_cached_values=true independent_reader=openpyxl_3_1_5 recovery_roundtrip=true')


if __name__ == '__main__':
    unittest.main()
