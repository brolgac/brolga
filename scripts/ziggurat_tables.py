#!/usr/bin/env python3
"""Generates the tables behind RandomGenerator's default nextGaussian and nextExponential.

  scripts/ziggurat_tables.py            write jstdlib/java/util/random/ZigguratTables.java
  scripts/ziggurat_tables.py --check    confirm the committed file matches what this script makes

The samplers are McFarland's modified ziggurat (J. Stat. Comput. Simul. 86 (2016) 1281-1294).
Everything here comes from the paper's construction and plain mathematics, in 60-digit decimal
arithmetic:

  * 256 layers that each hold area 1/256 of the half-normal (or exponential) density and lie
    completely under it. Layer i is the strip of heights between the top of layer i-1 and its own
    top; its rectangle reaches the density at length x_i, and x_i solves
    x * (density(x) - previous top) = 1/256.
  * The mass the rectangles leave over splits into overhang pieces: the tail beyond the widest
    layer (piece 0), the wedge right of each layer's rectangle (piece i, between lengths x_i and
    x_(i-1)), and the cap above the last layer. Each piece's area is an integral of the density.
  * An alias table over 256 slots picks a piece with probability proportional to its area. It is
    built by Vose's method on exact rational weights; the two or three slots that no piece fills
    carry zero weight and are never chosen. A slot's threshold is its own share of the slot, in
    units of 2^-56.

The script asserts that the pieces' areas add up to the mass the rectangles leave over.

Why the output distribution is exact
------------------------------------
Let f be the density (half-normal or exponential; f is decreasing), n the number of layers, and
x_0 > x_1 > ... > x_(n-1) the layer lengths. Layer i is the rectangle [0, x_i] x [f(x_(i-1)),
f(x_i)] (with f(x_(-1)) = 0 for the first layer). It has area 1/256 and lies under f, because f(x)
>= f(x_i) for x <= x_i. The layers occupy disjoint height bands, so the part of the region under
f that no layer covers, the overhang, has area 1 - n/256. It splits into pieces that do not
overlap:

  * the tail, the part under f right of x_0;
  * the wedge i, the part of the box [x_i, x_(i-1)] x [f(x_(i-1)), f(x_i)] under f, for i >= 1;
  * the cap, the part of the box [0, x_(n-1)] x [f(x_(n-1)), f(0)] under f.

A wedge's box holds all of the region under f in its lengths and heights, and the region under f
there is {y <= f(x)}, so a uniform point of the box that passes y <= f(x) is a uniform point of
the piece. The cap is the same.

A uniform point of the whole region under f has x-coordinate with density f. The sampler makes
such a point's x-coordinate in two steps that together draw from the right mixture:

  1. The low byte of the first draw picks one of 256 slots with probability 1/256 each. Slot i < n
     means layer i, whose x-coordinate is uniform on [0, x_i] because a uniform point of a
     rectangle has a uniform first coordinate; the sampler needs no test. Each of the other 256 -
     n slots means the overhang. The mixture weight of every layer is therefore 1/256, which is
     its area, and the overhang gets 1 - n/256, which is its area.
  2. In the overhang, the alias table picks a piece with probability proportional to its area
     (the property the selftest checks exactly, below), and the sampler draws uniform points of
     that piece's box until one lies under f. By the previous paragraph the accepted point is
     uniform on the piece, so the piece's x-coordinate has the density of its piece, and the
     mixture over pieces with weights proportional to area is the x-coordinate of a uniform
     point of the overhang.

The tail piece has its own exact method. For the exponential density, the part
beyond x_0 is x_0 plus a fresh exponential sample, because e^-(x_0 + t) = e^-x_0 e^-t, so the
sampler adds x_0 and starts over. For the normal density it is Marsaglia's tail method: with
a = x_0, X = E1/a and an exponential E2 independent of it, the pair is kept when 2 E2 >= X^2. A kept
X has density proportional to a e^(-aX) e^(-X^2/2), and a + X then has density proportional to
e^(-(a + X)^2/2), the normal density right of a. Both E1 and E2 come from the exponential sampler,
which does not depend on the normal one.

The normal sample is the length with a sign. The sign is bit 8 of the first draw. The slot is
bits 0 to 7 and the uniform in [0, 1) is bits 11 to 63, so the three are independent and the
sign is a fair coin independent of the length. The piece choice and each box point use draws of
their own.

What stays approximate is stated: the double rounding of the layer lengths and heights, of the
53-bit uniform, of the products that scale it and of `Math.exp` in the acceptance test; and the
alias thresholds, each of which is rounded to a multiple of 2^-56, so that no piece's
probability is off by more than 2^-57.

What the selftest verifies (`ziggurat_tables.py selftest`, run by `just check`), for both
densities and in the script's 80-digit arithmetic:

  * the lengths decrease, and every layer has area 1/256 to better than 1e-60;
  * the pieces' areas are positive, add up to 1 - n/256, and sampled wedges agree with a second
    computation of the integral by Romberg quadrature (the sum test alone cannot find an error in
    the erf series, because the erf terms cancel in it);
  * each alias row is exact: the probability that the table gives each piece, computed in
    rational arithmetic from the unrounded shares, equals the piece's area over the overhang's
    area with no error at all. After rounding the shares to multiples of 2^-56 it is within 2^-57,
    the slots that no piece fills have threshold 0, and no alias row points at one of them.
"""

import sys
from fractions import Fraction
from decimal import Decimal, getcontext
from pathlib import Path

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent))
import tables  # noqa: E402

OUTPUT = tables.ROOT / "jstdlib" / "java" / "util" / "random" / "ZigguratTables.java"
LAYERS = 256
getcontext().prec = 80
THRESHOLD_BITS = 56


def pi():
    """pi from Machin's formula."""
    def arctan_inverse(n):
        total, term, n2, k = Decimal(0), Decimal(1) / n, n * n, 0
        while abs(term) > Decimal(10) ** -62:
            total += term / (2 * k + 1)
            term = -term / n2
            k += 1
        return total
    return 16 * arctan_inverse(5) - 4 * arctan_inverse(239)


HALF_NORMAL_SCALE = (2 / pi()).sqrt()


def half_normal(x):
    return HALF_NORMAL_SCALE * (-(x * x) / 2).exp()


def exponential(x):
    return (-x).exp()


def layer_lengths(density, start):
    """The layer lengths, widest (lowest) layer first. Layer i spans the heights from the top of
    layer i-1 to its own top, which is where its right edge meets the density, and has area
    1/LAYERS, so its length x solves x * (density(x) - previous top) = 1/LAYERS. The product
    rises and then falls on (0, previous length); the layer is the larger root."""
    target = Decimal(1) / LAYERS
    lengths, previous_top, limit = [], Decimal(0), start
    while True:
        def area(x):
            return x * (density(x) - previous_top)
        low, high = Decimal(0), limit
        for _ in range(200):
            third = (high - low) / 3
            if area(low + third) < area(high - third):
                low += third
            else:
                high -= third
        peak = (low + high) / 2
        if area(peak) < target:
            return lengths
        low, high = peak, limit
        for _ in range(250):
            middle = (low + high) / 2
            if area(middle) >= target:
                low = middle
            else:
                high = middle
        x = (low + high) / 2
        lengths.append(x)
        previous_top, limit = density(x), x


def log_density(density):
    """The unnormalised density the samplers compare against: exp(-x*x/2) and exp(-x)."""
    return {half_normal: lambda x: (-(x * x) / 2).exp(), exponential: exponential}[density]


def java_double(value):
    return repr(float(value))


def java_array(kind, name, values, doc):
    rows = [", ".join(values[at:at + 4]) for at in range(0, len(values), 4)]
    body = ",\n        ".join(rows)
    return f"    /** {doc} */\n    static final {kind}[] {name} = {{\n        {body}\n    }};\n"


def erf(x):
    """erf by its Taylor series; accurate to the working precision for 0 <= x <= 15."""
    total, term, n = Decimal(0), x, 0
    x2 = x * x
    while abs(term) > Decimal(10) ** -78:
        total += term / (2 * n + 1)
        n += 1
        term = -term * x2 / n
    return 2 * total / pi().sqrt()


def pieces(kind, lengths):
    """The areas of the overhang pieces: the tail, the wedge of each layer after the first, and the
    cap above the last layer, as fractions of the whole density."""
    scale = {"normal": lambda x: erf(x / Decimal(2).sqrt()), "exponential": lambda x: 1 - (-x).exp()}[kind]
    density = {"normal": half_normal, "exponential": exponential}[kind]
    count = len(lengths)
    areas = [1 - scale(lengths[0])]
    for i in range(1, count):
        areas.append(scale(lengths[i - 1]) - scale(lengths[i])
                     - density(lengths[i - 1]) * (lengths[i - 1] - lengths[i]))
    areas.append(scale(lengths[-1]) - density(lengths[-1]) * lengths[-1])
    leftover = 1 - Decimal(count) / LAYERS
    assert abs(sum(areas) - leftover) < Decimal(10) ** -50, (kind, sum(areas), leftover)
    return areas


def alias_shares(areas):
    """Vose's alias method over LAYERS slots, with exact weights. Returns (alias, share) lists: slot
    s gives piece s with probability share[s], an exact fraction, and piece alias[s] otherwise."""
    weights = [Fraction(a) for a in areas] + [Fraction(0)] * (LAYERS - len(areas))
    total = sum(weights)
    scaled = [w * LAYERS / total for w in weights]
    alias = list(range(LAYERS))
    share = [Fraction(1)] * LAYERS
    small = [i for i, w in enumerate(scaled) if w < 1]
    large = [i for i, w in enumerate(scaled) if w >= 1]
    while small and large:
        s, big = small.pop(), large.pop()
        share[s], alias[s] = scaled[s], big
        scaled[big] -= 1 - scaled[s]
        (small if scaled[big] < 1 else large).append(big)
    return alias, share


def alias_table(areas):
    """The alias method's rows as the sampler reads them: (alias, threshold) lists. Slot s gives
    piece s when a draw's 56 bits are below threshold[s], and alias[s] otherwise."""
    alias, share = alias_shares(areas)
    return alias, [round(f * 2 ** THRESHOLD_BITS) for f in share]


def kind_arrays(kind, density, start, count, prefix, noun):
    article = "an" if noun[0] in "aeiou" else "a"
    lengths = layer_lengths(density, Decimal(start))
    assert len(lengths) == count, (kind, len(lengths))
    alias, threshold = alias_table(pieces(kind, lengths))
    heights = [java_double(log_density(density)(x)) for x in lengths] + ["1.0"]
    return [
        java_array("double", f"{prefix}_LENGTH", [repr(float(x)) for x in lengths],
                   f"Length of each {noun} layer, widest first."),
        java_array("double", f"{prefix}_HEIGHT", heights,
                   f"The unnormalised density at each {noun} layer's length, then 1 for the cap above the last layer."),
        java_array("int", f"{prefix}_ALIAS", [str(a) for a in alias],
                   f"The overhang piece {article} {noun} slot gives when the draw is not below its threshold."),
        java_array("long", f"{prefix}_THRESHOLD", [f"{t}L" for t in threshold],
                   "Draws below this value (after dropping the slot byte) give the slot's own piece."),
    ]


# kind, density, start of the layer search, layer count, array prefix, noun
KINDS = (
    ("normal", half_normal, 12, 253, "NORMAL", "normal"),
    ("exponential", exponential, 40, 252, "EXPONENTIAL", "exponential"),
)


def generate():
    parts = [array for kind in KINDS for array in kind_arrays(*kind)]
    text = f"""package java.util.random;

/**
 * Tables for {{@link Ziggurat}}.
 *
 * <p>Generated by scripts/ziggurat_tables.py; do not edit.
 */
final class ZigguratTables {{
    private ZigguratTables() {{
    }}

""" + "\n".join(parts) + "}\n"
    return {OUTPUT: text.encode()}


def romberg(function, low, high, levels=13):
    """The integral of `function` over [low, high] by Romberg's method on 2^(levels-1) intervals (4096 by default),
    for a function that is smooth on the interval."""
    rows = [[(function(low) + function(high)) * (high - low) / 2]]
    for level in range(1, levels):
        steps = 2 ** (level - 1)
        width = (high - low) / (2 * steps)
        midpoints = sum(function(low + (2 * k + 1) * width) for k in range(steps))
        row = [rows[-1][0] / 2 + width * midpoints]
        for column in range(1, level + 1):
            row.append(row[-1] + (row[-1] - rows[-1][column - 1]) / (4 ** column - 1))
        rows.append(row)
    return rows[-1][-1]


def selftest():
    """Checks the facts the sampler's exactness rests on (see the header), for both densities."""
    tiny = Decimal(10) ** -60
    for kind, density, start, count, _, _ in KINDS:
        lengths = layer_lengths(density, Decimal(start))
        assert len(lengths) == count, (kind, len(lengths))
        assert all(a > b > 0 for a, b in zip(lengths, lengths[1:])), kind
        previous_top = Decimal(0)
        for i, x in enumerate(lengths):
            area = x * (density(x) - previous_top)
            assert abs(area - Decimal(1) / LAYERS) < tiny, (kind, i, area)
            previous_top = density(x)

        areas = pieces(kind, lengths)
        assert all(a > 0 for a in areas), kind
        assert abs(sum(areas) - (1 - Decimal(count) / LAYERS)) < tiny, kind
        # The sum cannot see the erf series, whose terms cancel in it, so a second computation of
        # the integrals covers the first piece's complement, the first wedge, a middle one, the
        # last wedge and the cap.
        for i in (1, count // 2, count - 1):
            wedge = romberg(lambda x: density(x) - density(lengths[i - 1]), lengths[i], lengths[i - 1])
            assert abs(wedge - areas[i]) < Decimal(10) ** -30, (kind, i, wedge, areas[i])
        cap = romberg(lambda x: density(x) - density(lengths[-1]), Decimal(0), lengths[-1])
        assert abs(cap - areas[-1]) < Decimal(10) ** -30, (kind, cap, areas[-1])
        head = romberg(density, Decimal(0), lengths[0])
        assert abs(1 - head - areas[0]) < Decimal(10) ** -30, (kind, head, areas[0])

        alias, share = alias_shares(areas)
        weights = [Fraction(a) for a in areas] + [Fraction(0)] * (LAYERS - len(areas))
        total = sum(weights)
        _, threshold = alias_table(areas)
        exact = [Fraction(0)] * LAYERS
        rounded = [Fraction(0)] * LAYERS
        for slot in range(LAYERS):
            assert 0 <= share[slot] <= 1, (kind, slot)
            own = Fraction(threshold[slot], 2 ** THRESHOLD_BITS)
            for piece, chance, got in ((slot, share[slot], own), (alias[slot], 1 - share[slot], 1 - own)):
                exact[piece] += chance / LAYERS
                rounded[piece] += got / LAYERS
        for piece in range(LAYERS):
            assert exact[piece] == weights[piece] / total, (kind, piece)
            assert abs(rounded[piece] - exact[piece]) <= Fraction(1, 2 ** (THRESHOLD_BITS + 1)), (kind, piece)
        for slot in range(len(areas), LAYERS):
            assert threshold[slot] == 0 and alias[slot] < len(areas), (kind, slot)
        assert all(0 <= t <= 2 ** THRESHOLD_BITS for t in threshold), kind
    print("ziggurat tables selftest: ok")


WHAT = ("scripts/ziggurat_tables.py", "ziggurat tables")


def check():
    return tables.check(generate, WHAT, releases=())


if __name__ == "__main__":
    if sys.argv[1:] == ["selftest"]:
        selftest()
        sys.exit(0)
    sys.exit(tables.main(__doc__, generate, WHAT, releases=()))
