# SPDX-License-Identifier: Apache-2.0
"""Actual public Kotlin/file/lock/XLSX execution. Independent mpmath is explicitly installed,
not silently downloaded. General discovery skips absent tools; strict runner rejects skips.
"""
from collections import Counter
from decimal import Decimal, localcontext, ROUND_CEILING, ROUND_FLOOR
import math
import os
from pathlib import Path
import random
import subprocess
import sys
import tempfile
import unittest
from bootstrap_host_tools import environment

ROOT = Path(__file__).resolve().parents[1]
CACHE = Path.home() / '.cache/fusion-host-r23'
sys.path.insert(0, str(ROOT.parent / '.cache/r180/python'))
sys.path.insert(0, str(CACHE / 'python'))
try:
    import mpmath as mp
except ImportError:
    mp = None
try:
    import openpyxl
except ImportError:
    openpyxl = None


def array(xs):
    return '{' + ','.join(repr(float(x)) for x in xs) + '}'


def statistical_cases():
    if mp is None:
        raise RuntimeError('Independent mpmath missing')
    mp.mp.dps = 70
    def mean(xs):
        return mp.fsum(xs) / len(xs)
    def variance(xs):
        avg = mean(xs)
        return mp.fsum((x - avg) ** 2 for x in xs) / (len(xs) - 1)
    def skew(xs):
        avg = mean(xs)
        sd = mp.sqrt(mp.fsum((x - avg) ** 2 for x in xs) / len(xs))
        return mp.fsum(((x - avg) / sd) ** 3 for x in xs) / len(xs)
    rng = random.Random(180)
    cases = []
    def add(formula, value):
        cases.append((formula, float(value)))
    for i in range(90):
        scale = [1., 1e-200, 1e200][i % 3]
        xf = [rng.uniform(-10, 10) * scale for _ in range(rng.randrange(3, 15))]
        yf = [rng.uniform(-5, 20) * scale for _ in range(rng.randrange(2, 17))]
        xs, ys = list(map(mp.mpf, xf)), list(map(mp.mpf, yf))
        vx, vy = variance(xs), variance(ys)
        nx, ny = len(xs), len(ys)
        ratio = vx / vy
        p = mp.betainc(mp.mpf(nx-1)/2, mp.mpf(ny-1)/2, 0, (nx-1)*ratio / ((nx-1)*ratio+ny-1), regularized=True)
        add(f'=F.TEST({array(xf)},{array(yf)})', 2*min(p, 1-p))
        for kind in [2, 3]:
            if kind == 2:
                v = ((nx-1)*vx+(ny-1)*vy)/(nx+ny-2)
                t = (mean(xs)-mean(ys))/mp.sqrt(v*(mp.mpf(1)/nx+mp.mpf(1)/ny))
                df = mp.mpf(nx+ny-2)
            else:
                t = (mean(xs)-mean(ys))/mp.sqrt(vx/nx+vy/ny)
                df = (vx/nx+vy/ny)**2 / ((vx/nx)**2/(nx-1)+(vy/ny)**2/(ny-1))
            p = mp.betainc(df/2, mp.mpf('.5'), 0, df/(df+t*t), regularized=True)
            add(f'=T.TEST({array(xf)},{array(yf)},2,{kind})', p)
            add(f'=T.TEST({array(xf)},{array(yf)},1,{kind})', p/2)
        add(f'=SKEW.P({array(xf)})', skew(xs))
        mu = mp.mpf(float(rng.uniform(-5, 5)*scale))
        for known in [False, True]:
            sigma = mp.mpf(float(3*scale)) if known else mp.sqrt(vx)
            z = (mean(xs)-mu)/(sigma/mp.sqrt(nx))
            p = mp.erfc(z/mp.sqrt(2))/2
            add(f'=Z.TEST({array(xf)},{float(mu)!r}' + (f',{float(sigma)!r})' if known else ')'), p)
        # A real variable paired difference; not independent-array statistics disguised as paired.
        pairedf = [float(x + rng.uniform(-2, 4)*scale) for x in xf]
        diffs = [x-mp.mpf(y) for x, y in zip(xs, pairedf)]
        t = mean(diffs)/(mp.sqrt(variance(diffs))/mp.sqrt(nx))
        df = mp.mpf(nx-1)
        p = mp.betainc(df/2, mp.mpf('.5'), 0, df/(df+t*t), regularized=True)
        add(f'=T.TEST({array(xf)},{array(pairedf)},2,1)', p)
    for a, e in [([2, 1, 1, 2], [1.5]*4), ([200, 1, 1, 200], [100.5]*4), ([4, 8, 12], [8, 8, 8])]:
        stat = sum((mp.mpf(x)-y)**2/y for x, y in zip(a, e))
        df = 1 if len(a) == 4 else len(a)-1
        p = mp.gammainc(mp.mpf(df)/2, stat/2, mp.inf, regularized=True)
        aa = '{'+','.join(map(str,a[:2]))+';'+','.join(map(str,a[2:]))+'}' if len(a)==4 else array(a)
        ee = '{'+','.join(map(str,e[:2]))+';'+','.join(map(str,e[2:]))+'}' if len(e)==4 else array(e)
        add(f'=CHISQ.TEST({aa},{ee})', p)
    return cases


class R180Execution(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.env = environment(CACHE)
        if not Path(cls.env['KOTLINC']).is_file():
            raise unittest.SkipTest('Host Kotlin compiler missing; no execution claimed')
        cls.temp = tempfile.TemporaryDirectory(prefix='r180-system-')
        cls.addClassCleanup(cls.temp.cleanup)
        cls.work = Path(cls.temp.name)
        sources = sorted((ROOT / 'format/archive/src/main').rglob('*.kt')) + sorted((ROOT / 'format/ooxml/src/main').rglob('*.kt'))
        sources += [ROOT / p for p in ['feature/notes/src/main/kotlin/dev/fusion/notes/NoteFiles.kt',
                    'feature/notes/src/main/kotlin/dev/fusion/notes/NoteLinks.kt', 'feature/notes/src/main/kotlin/dev/fusion/notes/NoteSearch.kt',
                    'testing/src/r180/kotlin/dev/fusion/testing/R180Checks.kt']]
        result = subprocess.run([cls.env['KOTLINC'], '-jvm-target', '17', '-Werror', '-d', str(cls.work/'classes'), *map(str,sources)],
                                env=cls.env, capture_output=True, text=True, timeout=240)
        if result.returncode:
            raise AssertionError(result.stdout+result.stderr)
        cls.java = [str(Path(cls.env['JAVA_HOME'])/'bin/java'), '-Xmx512m', '-cp', str(cls.work/'classes')+os.pathsep+str(CACHE/'node_modules/kotlin-compiler/lib/kotlin-stdlib.jar'), 'dev.fusion.testing.R180Checks']
        print(f'R180_CLOSURE_OK production_sources={len(sources)-1} compiler_warnings=0 host_only=true')

    def formula(self, formulas):
        p = subprocess.run(self.java+['formula'], input='\n'.join(formulas)+'\n', env=self.env, capture_output=True, text=True, timeout=90, check=True)
        rows = p.stdout.splitlines()
        self.assertEqual(len(formulas), len(rows), p.stderr)
        return rows

    def test_actual_saved_note_search_files_locks_fulltext_and_maximum_pages(self):
        p = subprocess.run(self.java+['notes',str(self.work/'notes')], env=self.env,capture_output=True,text=True,timeout=60,check=True)
        self.assertIn('R180_NOTES_OK assertions=23',p.stdout)
        print(p.stdout.strip())

    def test_applied_review_types_errors_order_readonly_and_recovery(self):
        p = subprocess.run(self.java+['review',str(self.work/'review')], env=self.env,capture_output=True,text=True,timeout=60,check=True)
        self.assertIn('R180_REVIEW_OK assertions=16',p.stdout)
        if openpyxl is None:
            self.fail('Independent openpyxl required for this workbook acceptance')
        with (self.work/'review/review.xlsx').open('rb') as stream:
            book = openpyxl.load_workbook(stream,data_only=True)
            try:
                sheet = book.active
                self.assertEqual('#DIV/0!',sheet['B2'].value)
                self.assertEqual('e',sheet['B2'].data_type)
                self.assertEqual('=1/0',sheet['A2'].value)
                self.assertEqual('s',sheet['A2'].data_type)
                self.assertEqual(43,sheet['A1'].value)
                self.assertEqual('last',sheet['Z100'].value)
                self.assertIs(True,sheet['C2'].value)
            finally:
                book.close()
        print(p.stdout.strip()+' independent_reader=openpyxl')

    @unittest.skipIf(mp is None,'Independent mpmath missing; no numeric acceptance')
    def test_statistical_public_api_against_70_digit_independent_oracle(self):
        cases = statistical_cases()
        rows = self.formula([f for f,_ in cases])
        worst = 0.
        for (f,want), row in zip(cases,rows,strict=True):
            self.assertTrue(row.startswith('N:') and ';' not in row, f+': '+row)
            got = float(row[2:]); self.assertTrue(math.isfinite(got),f)
            error = abs(got-want)
            worst = max(worst,error)
            self.assertLessEqual(error,max(abs(want)*3e-11, 2e-14 if abs(want)>1e-10 else 1e-290), f'{f}: {got} != {want}')
        print(f'R180_STATS_OK cases={len(cases)} mp_digits=70 max_absolute_error={worst} public_API=true')

    def test_precise_rounding_independent_decimal_and_array_mode_shape(self):
        rng = random.Random(180140)
        cases = []
        for _ in range(180):
            x = rng.randrange(-100000,100000)/1000
            step = rng.choice([.01,.1,.5,1.,2.,1e-300,1e300])
            for name in ['CEILING.PRECISE','FLOOR.PRECISE','ISO.CEILING']:
                with localcontext() as ctx:
                    ctx.prec = 750
                    a,b = Decimal(str(x)),Decimal(str(step))
                    direction = ROUND_FLOOR if name=='FLOOR.PRECISE' else ROUND_CEILING
                    want = float((a/b).to_integral_value(rounding=direction)*b)
                cases.append((f'={name}({x!r},{step!r})',want))
        cases += [(f'={fn}({x},{s})',v) for fn in ['CEILING.PRECISE','FLOOR.PRECISE','ISO.CEILING'] for x,s,v in [('0.14','.01',.14),('1e300','1e-300',1e300),('5','0',0.)]]
        rows = self.formula([f for f,_ in cases])
        for (f,want),row in zip(cases,rows,strict=True):
            self.assertEqual(want,float(row[2:]),f+': '+row)
        modes=[]
        for _ in range(100):
            xs=[rng.randrange(-6,7) for _ in range(rng.randrange(1,35))]
            counts=Counter(xs); best=max(counts.values())
            want='E:#N/A' if best<2 else ';'.join(f'N:{float(x)}' for x in counts if counts[x]==best)
            modes.append(('=MODE.MULT('+','.join(map(str,xs))+')',want))
        modes += [('=MODE.MULT(0,-0,1,1)','N:0.0;N:1.0'),('=MODE.MULT({1,#DIV/0!})','E:#DIV/0!'),('=MODE.MULT(1)','E:#N/A')]
        self.assertEqual([w for _,w in modes],self.formula([f for f,_ in modes]))
        print(f'R180_ROUNDING_MODE_OK decimal_cases={len(cases)} full_array_cases={len(modes)} no_scalar_only_shortcut=true')

    def test_types_domain_errors_and_unequal_sample_patch_attacks(self):
        cases=[
            ('=T.TEST({1,2,3},{4,5},2,1)','#N/A'),
            ('=T.TEST({1,2,3},{1,2,3},2,1)','#DIV/0!'),
            ('=T.TEST({1,2,3},{4,5,6},2,1)','#DIV/0!'),
            ('=T.TEST({1,2},{1,2},3,2)','#NUM!'),
            ('=T.TEST({1,2},{1,2},2,"bad")','#VALUE!'),
            ('=T.TEST({1,#DIV/0!},{1,2,3},2,2)','#DIV/0!'),
            ('=F.TEST({1,1},{2,3,4})','#DIV/0!'),
            ('=F.TEST({1,2},{#REF!,2})','#REF!'),
            ('=Z.TEST({"text",TRUE},1)','#N/A'),
            ('=Z.TEST({1,1},1)','#DIV/0!'),
            ('=Z.TEST({1,2},1,0)','#NUM!'),
            ('=Z.TEST({1,2},1,null)','#NAME?'),
            ('=SKEW.P(1,2)','#DIV/0!'),('=SKEW.P(1,1,1)','#DIV/0!'),
            ('=SKEW.P("bad")','#VALUE!'),('=SKEW.P(#REF!)','#REF!'),
            ('=CHISQ.TEST({1,2},{1,2,3})','#N/A'),
            ('=CHISQ.TEST({1,2},{1,0})','#DIV/0!'),
            ('=CHISQ.TEST({-1,2},{1,2})','#NUM!'),
        ]
        self.assertEqual(['E:'+w for _,w in cases],self.formula([f for f,_ in cases]))
        extremes = [('=F.TEST({1e200,2e200,4e200},{1e-200,2e-200,4e-200})','N:0.0'),
                    ('=F.TEST({1e-200,2e-200,4e-200},{1e200,2e200,4e200})','N:0.0'),
                    ('=T.TEST({1,2,4},{4,5,7},2,1)','E:#DIV/0!')]
        self.assertEqual([w for _,w in extremes],self.formula([f for f,_ in extremes]))
        same=[('=Z.TEST({1,2,3},2,)','=Z.TEST({1,2,3},2)'),
              ('=T.TEST({1,2,4},{2,4,7},2.9,2.9)','=T.TEST({1,2,4},{2,4,7},2,2)')]
        for a,b in same:
            self.assertEqual(*self.formula([a,b]))
        print(f'R180_DOMAIN_OK errors={len(cases)} optional_and_truncation_pairs={len(same)}')


if __name__=='__main__':
    unittest.main()
