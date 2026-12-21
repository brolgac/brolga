#!/usr/bin/env python3
"""Compares two MathBits.java output files input by input.

Usage: math_bits_compare.py A B. Prints a Markdown table with one row per method: the inputs
compared, value mismatches, NaN payload mismatches, and the largest distance in units in the
last place. Two NaN results with different bits count as a payload mismatch, not a value
mismatch. Exits 1 if any value differs.
"""

import struct
import sys
from array import array

CHUNK = 8192


def read_block(f):
    head = f.read(2)
    if not head:
        return None
    (n,) = struct.unpack(">H", head)
    name = f.read(n).decode()
    kind = f.read(1).decode()
    (count,) = struct.unpack(">i", f.read(4))
    return name, kind, f.read(8 * count)


def is_nan(kind, v):
    if kind == "D":
        return (v >> 52) & 0x7FF == 0x7FF and v & ((1 << 52) - 1) != 0
    if kind == "F":
        return (v >> 23) & 0xFF == 0xFF and v & ((1 << 23) - 1) != 0
    return False


def ordered(kind, v):
    """Maps float bits to integers that order the floats, so a difference counts ulps."""
    sign = 1 << 63 if kind == "D" else 1 << 31
    v &= (sign << 1) - 1
    return v if v < sign else sign - v


def compare(kind, a, b):
    values = payload = 0
    max_ulps = 0
    nan_vs_number = False
    for start in range(0, len(a), CHUNK):
        ca, cb = a[start:start + CHUNK], b[start:start + CHUNK]
        if ca == cb:
            continue
        xs, ys = array("Q", ca), array("Q", cb)
        if sys.byteorder == "little":
            xs.byteswap()
            ys.byteswap()
        for x, y in zip(xs, ys):
            if x == y:
                continue
            nx, ny = is_nan(kind, x), is_nan(kind, y)
            if nx and ny:
                payload += 1
                continue
            values += 1
            if kind in "DF":
                if nx or ny:
                    nan_vs_number = True
                else:
                    max_ulps = max(max_ulps, abs(ordered(kind, x) - ordered(kind, y)))
    if not values or kind not in "DF":
        return values, payload, "-"
    return values, payload, "NaN vs number" if nan_vs_number else str(max_ulps)


def main():
    rows = []
    with open(sys.argv[1], "rb") as fa, open(sys.argv[2], "rb") as fb:
        while True:
            a, b = read_block(fa), read_block(fb)
            if a is None and b is None:
                break
            if a is None or b is None or a[:2] != b[:2] or len(a[2]) != len(b[2]):
                sys.exit(f"the files disagree on layout at {a and a[:2]} / {b and b[:2]}")
            name, kind, data = a
            rows.append((name, len(data) // 8, *compare(kind, data, b[2])))
    print("| Method | Inputs | Value mismatches | NaN payload mismatches | Max ulps |")
    print("|---|---:|---:|---:|---|")
    for name, n, values, payload, max_ulps in rows:
        print(f"| `{name}` | {n:,} | {values:,} | {payload:,} | {max_ulps} |")
    sys.exit(1 if any(r[2] for r in rows) else 0)


if __name__ == "__main__":
    main()
