# 0029: `StrictMath` is a port of fdlibm; `Math` keeps its own results

- Status: adopted
- Date: 2026-12-06

## Decision

- `StrictMath`'s twelve transcendental functions (`sin`, `cos`, `tan`, `log`, `log10`, `log1p`, `sinh`, `cosh`, `tanh`, `cbrt`, `atan2`, `hypot`) are natives backed by a Rust port of netlib's fdlibm 5.3 in `crates/brolga-rt/src/fdlibm/`. The owner approved the port on 2026-12-06 on condition that the licence notices are kept.
- `Math`'s transcendental functions keep the `libm` crate's results. They stay inside the API's error bound and are not HotSpot's bits.
- NaN results are compared as NaN. NaN payload bits are not matched.

## Source and licence

- Origin: `https://www.netlib.org/fdlibm/`, fetched 2026-12-06, 84 files, hash recorded in `crates/brolga-rt/LICENSE-FDLIBM`. OpenJDK's copy and HotSpot's source were not opened.
- Each Rust file starts with the Sun notice of the C file it ports. `LICENSE-FDLIBM` carries the three notice variants and the files each covers. The notices permit use, copying, modification and distribution provided the notice is preserved.

## Evidence

- `tests/probes/MathBits.java`, 2,000,000 seeded inputs per method in four kinds (random bits, main range, spread over exponents, near breakpoints) plus special values, against OpenJDK 25.0.5.1: 0 value mismatches on all 105 `StrictMath` methods but `random`. NaN payloads differ in 22 methods.
- Before the port `StrictMath` delegated to `Math`, and 12 functions differed: `atan2` on 11.75% of inputs, `cbrt` 8.28%, `hypot` 2.18%, the others under 1%. The cause per function is in the port's report: the `libm` crate ports musl, FreeBSD and CORE-MATH, which rewrote fdlibm's algorithms. `cbrt` differed because the crate's is correctly rounded and fdlibm's is not.
- `Math` against HotSpot: 0.01% to 10.9% of inputs differ, by 1 to 3 ulps. Checked with mpmath, ours is inside the API bound on every one of 2,000,000 inputs per function.
- HotSpot's own `Math.sinh` and `Math.cosh` exceed the 2.5-ulp bound on 3 of 2,000,000 inputs each, all with |x| between 710.46 and 710.47 (worst `sinh(710.473899067992)`, 2.564 ulps), confirmed at 400 bits. HotSpot's results there equal fdlibm's.
- HotSpot's `Math` bits are the same on Zen 4, Raptor Lake and Zen 5, and with `-XX:-UseLibmIntrinsic` they equal `StrictMath` on all 20 functions.
- Cost: hello +4,120 bytes; compile budget unchanged; per call from 34% faster (`cbrt`) to 121% slower (`hypot`), all under 28 ns.
- The wider probe also found two library defects, fixed with the port: `StrictMath.copySign` with a NaN sign argument, and `Math.scalb` rounding twice into the subnormal range.

## Given up

- A program that prints `Math.sin(x)` to full precision can print a last digit different from the JVM's. The README says so.
- Routing `Math.sinh` and `Math.cosh` to fdlibm would match HotSpot and put three inputs in two million outside the documented bound, so it is not done.

## What would reopen it

- A real program whose output depends on `Math`'s last bit. The sized option is a project setting that makes `Math` match HotSpot's intrinsics, which needs their algorithms derived from probes, not from HotSpot's source.
- A program that reads NaN payloads through `doubleToRawLongBits`.
