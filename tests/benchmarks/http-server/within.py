#!/usr/bin/env python3
"""Finds the most requests a second that a server answers with a p99 under 10 ms.

usage: within.py WORK JDK RUNTIME CPUS MOST NAME

MOST is the server's maximum throughput, measured with ramp.py at a rate of 0. One fresh server runs
at full load for 40 seconds to warm up, and at half of MOST for 20 seconds, so that nothing is left
over from the full load. Then come nine steps of 20 seconds, from 80% to 100% of MOST.
The answer is the last step before the first one that misses the limit, so one lucky step above it
doesn't count. A response time counts from the moment the request was due. Writes the steps and the
answer to WORK/runs/NAME.within, and fails when the first step already misses the limit.
"""
import json
import pathlib
import subprocess
import sys

from reduce import reduced

LIMIT_MS = 10
STEP_S = 20
WARM_UP_SHARES = [0, 0, 0.5]
SHARES = [0.8 + 0.025 * i for i in range(9)]


def within(steps):
    """The highest rate up to which every step keeps the limit, or None."""
    best = None
    for step in steps:
        # Requests come at random moments, so their number varies by a few tenths of a percent.
        if step["answered"] < 0.99 * step["due"] or step["ms"][2] >= LIMIT_MS:
            break
        best = step["rate"]
    return best


def main():
    work, jdk, runtime, cpus, most, name = sys.argv[1:]
    rates = [round(float(most) * share) for share in WARM_UP_SHARES + SHARES]
    here = pathlib.Path(__file__).parent
    subprocess.run([sys.executable, here / "ramp.py", work, jdk, runtime, cpus, str(STEP_S),
                    ",".join(map(str, rates)), name], check=True)
    runs = pathlib.Path(work) / "runs"
    steps = reduced(runs, name)["steps"][len(WARM_UP_SHARES):]
    best = within(steps)
    (runs / f"{name}.within").write_text(json.dumps({"runtime": runtime, "cpus": cpus, "limit_ms": LIMIT_MS,
                                                     "within": best, "steps": steps}) + "\n")
    for step in steps:
        print(f"{step['rate']:>8} {step['answered'] / step['due']:.1%} p99 {step['ms'][2]:.2f} ms")
    if best is None:
        sys.exit(f"{name}: the first step already misses {LIMIT_MS} ms")
    print(name, best)


if __name__ == "__main__":
    main()
