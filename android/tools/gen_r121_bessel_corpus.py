#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""R178 high-precision reference generator, not a binary64 product mirror.

Decimal(100-digit) DLMF series for base orders through x=32, least-term
asymptotic above, then recurrence. Product instead uses fixed quadrature for
K(x>1) and Y(8<x<32). Independent mpmath 1.3.0 checks are recorded in R178.
This source gate checks reproducibility, NOT execution or independent accuracy.
"""
from decimal import Decimal as D, localcontext
import math

GAMMA = D('0.5772156649015328606065120900824024310421593359399235988057672348848677267776646709369470632917467495')
PI = D('3.141592653589793238462643383279502884197169399375105820974944592307816406286208998628034825342117068')
NUM = '#NUM!'
VALUE = '#VALUE!'


def _series(x, n, modified):
    half = x / 2
    term = D(1) if n == 0 else half
    total = term
    harmonic = D(0)
    hn = D(n)
    correction = term * (harmonic if modified else harmonic + hn - 2 * GAMMA)
    derivative = D(0)
    for k in range(1, 1000):
        term *= half * half / (D(k) * (k + n)) * (1 if modified else -1)
        harmonic += D(1) / k
        hn += D(1) / (k + n)
        total += term
        correction += term * (harmonic if modified else harmonic + hn - 2 * GAMMA)
        if modified:
            derivative += harmonic * term * (2 * D(k) / x)
        if abs(term) < D('1e-95') and k > 100:
            break
    return total, correction, derivative


def _base(x, n, modified):
    if x <= 32:
        value, correction, derivative = _series(x, n, modified)
        log = (x / 2).ln()
        if modified:
            if n == 0:
                return -(log + GAMMA) * value + correction
            i0 = _series(x, 0, True)
            return i0[0] / x + (log + GAMMA) * value - i0[2]
        return (2 * log * value - correction - (2 / x if n else 0)) / PI
    term = D(1)
    even, odd, total = D(1), D(0), D(1)
    for k in range(1, 1000):
        nxt = term * (4 * n * n - (2 * k - 1)**2) / (8 * k * x)
        if abs(nxt) > abs(term):
            break
        term = nxt
        total += term
        signed = term if (k // 2) % 2 == 0 else -term
        if k % 2:
            odd += signed
        else:
            even += signed
        if abs(term) < D('1e-95'):
            break
    if modified:
        return (PI / (2 * x)).sqrt() * (-x).exp() * total
    xf = float(x)
    s = (math.sin(xf) - math.cos(xf)) / math.sqrt(2)
    c = (math.sin(xf) + math.cos(xf)) / math.sqrt(2)
    return (2 / (PI * x)).sqrt() * (D(s) * even + D(c) * odd if n == 0 else -D(c) * even + D(s) * odd)


def _evaluate(x, n, modified):
    if not math.isfinite(x) or not 1e-300 <= x <= 1e12 or not 0 <= n <= 1000:
        raise ValueError('bounded binary64 domain')
    with localcontext() as ctx:
        ctx.prec = 100
        x = D(str(x))
        a = _base(x, 0, modified)
        if n == 0:
            return float(a)
        b = _base(x, 1, modified)
        for i in range(1, n):
            a, b = b, 2 * i / x * b + (a if modified else -a)
        result = float(b)
        if not math.isfinite(result):
            raise ValueError('binary64 overflow')
        return result


def bessk(x, n):
    return _evaluate(x, n, True)


def bessy(x, n):
    return _evaluate(x, n, False)


def render():
    lines = ['function\targs\texpected']
    xs = [0.1, 0.2, 0.5, 1.0, 1.5, 2.0, 3.0, 4.0, 5.0, 7.0, 8.0, 8.001, 10.0, 11.0, 20.0, 31.999, 32.0, 32.001, 50.0, 100.0, 500.0]
    for name, fn in (('BESSELK', bessk), ('BESSELY', bessy)):
        for x in xs:
            for n in [0, 1, 2, 3, 5, 20]:
                try:
                    value = fn(x, n)
                except ValueError:
                    value = NUM
                lines.append(f'{name}\t{x},{n}\t{value if isinstance(value, str) else repr(value)}')
        for args, expected in [('0,0', NUM), ('-1,0', NUM), ('1,-1', NUM), ('0,-1', NUM), ('1', VALUE), ('1,0,0', VALUE), ('1,1001', NUM), ('1e13,0', NUM), ('1,-0.5', NUM)]:
            lines.append(f'{name}\t{args}\t{expected}')
    return '\n'.join(lines) + '\n'


if __name__ == '__main__':
    print(render(), end='')
