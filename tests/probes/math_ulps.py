#!/usr/bin/env python3
"""Measures each Math result's error against the exact value, in ulps.

Usage: math_ulps.py ARGS RESULTS... ARGS comes from `MathBits math-args`, and each RESULTS file
from `MathBits math` on one implementation. For every input whose exact result is a finite real,
the error is |result - exact| divided by the distance between the two doubles that bracket the
exact value, as the Math API defines an ulp. Prints the largest error per function and file, and
how many results exceed the API's bound. IEEEremainder is skipped: its result is exact by
definition, and so is atan2 with a zero argument, whose result depends on the zero's sign, which
mpmath does not model; the bit comparison covers both. Needs mpmath.
"""

import math
import multiprocessing
import struct
import sys

import mpmath

BOUNDS = {
    "sin": 1, "cos": 1, "tan": 1.25, "asin": 1, "acos": 1, "atan": 1, "exp": 1, "expm1": 1,
    "log": 1, "log10": 1, "log1p": 1, "sinh": 2.5, "cosh": 2.5, "tanh": 2.5, "cbrt": 1,
    "sqrt": 0.5, "atan2": 2, "hypot": 1.5, "pow": 1,
}
TRIG = {"sin", "cos", "tan"}

# The smallest magnitude that rounds to infinity: MAX_VALUE plus half its ulp.
OVERFLOW = mpmath.mpf(2) ** 1024 - mpmath.mpf(2) ** 970


def exact(name, x, y):
    if name == "cbrt":
        return mpmath.sign(x) * mpmath.cbrt(abs(x))
    if name == "atan2":
        return mpmath.atan2(x, y)
    if name == "hypot":
        return mpmath.hypot(x, y)
    if name == "pow":
        try:
            return mpmath.power(x, y)
        except ZeroDivisionError:
            return mpmath.inf
    return getattr(mpmath, name)(x)


def ulp_error(result, value):
    """|result - value| in ulps of value, or None when value is not a finite real double range."""
    if isinstance(value, mpmath.mpc) or not mpmath.isfinite(value):
        return None
    if abs(value) >= OVERFLOW:
        return 0.0 if math.isinf(result) and (result > 0) == (value > 0) else math.inf
    if math.isnan(result) or math.isinf(result):
        return math.inf
    if abs(value) > sys.float_info.max:
        return float(abs(mpmath.mpf(result) - value) / mpmath.ldexp(1, 971))
    near = float(value)
    lo = near if mpmath.mpf(near) <= value else math.nextafter(near, -math.inf)
    hi = math.nextafter(lo, math.inf)
    if math.isinf(hi):
        hi = lo + math.ulp(lo)
    return float(abs(mpmath.mpf(result) - value) / (mpmath.mpf(hi) - mpmath.mpf(lo)))


def index(path, width):
    """Lists each block of a MathBits file as (name, offset of its first value, value count)."""
    out = []
    with open(path, "rb") as f:
        while head := f.read(2):
            (n,) = struct.unpack(">H", head)
            name = f.read(n).decode()
            f.read(1)
            (count,) = struct.unpack(">i", f.read(4))
            out.append((name, f.tell(), count * width))
            f.seek(8 * count * width, 1)
    return out


def values(path, offset, count):
    with open(path, "rb") as f:
        f.seek(offset)
        return struct.unpack(f">{count}Q", f.read(8 * count))


def as_double(bits):
    return struct.unpack(">d", struct.pack(">Q", bits))[0]


def check(task):
    """One function's row: inputs checked, then the largest error and over-bound count per file."""
    name, args_path, args_at, results = task
    args = values(args_path, *args_at)
    results = [values(path, *at) for path, at in results]
    worst = [0.0] * len(results)
    over = [0] * len(results)
    checked = 0
    for i in range(len(args) // 2):
        x, y = as_double(args[2 * i]), as_double(args[2 * i + 1])
        if not (math.isfinite(x) and math.isfinite(y)):
            continue
        if name == "atan2" and (x == 0 or y == 0):
            continue
        extra = max(0, math.frexp(x)[1]) if name in TRIG else 0
        with mpmath.workprec(200 + extra):
            value = exact(name, mpmath.mpf(x), mpmath.mpf(y))
            errors = [ulp_error(as_double(r[i]), value) for r in results]
        if errors[0] is None:
            continue
        checked += 1
        for k, e in enumerate(errors):
            worst[k] = max(worst[k], e)
            over[k] += e > BOUNDS[name]
    return name, checked, worst, over


def main():
    args_path, result_paths = sys.argv[1], sys.argv[2:]
    indexes = [index(p, 1) for p in result_paths]
    tasks = []
    for k, (name, offset, count) in enumerate(index(args_path, 2)):
        assert all(ix[k][0] == name and 2 * ix[k][2] == count for ix in indexes), name
        if name in BOUNDS:
            tasks.append((name, args_path, (offset, count),
                          [(p, ix[k][1:]) for p, ix in zip(result_paths, indexes)]))
    print("| Function | Bound (ulps) | Inputs with a finite real result | "
          + " | ".join(f"Max error, {p}" for p in result_paths) + " | "
          + " | ".join(f"Over bound, {p}" for p in result_paths) + " |")
    print("|---|---:|---:|" + "---:|" * (2 * len(result_paths)))
    with multiprocessing.Pool() as pool:
        for name, checked, worst, over in pool.map(check, tasks):
            print(f"| `{name}` | {BOUNDS[name]} | {checked:,} | "
                  + " | ".join(f"{w:.3f}" for w in worst) + " | " + " | ".join(f"{o:,}" for o in over) + " |")


if __name__ == "__main__":
    main()
