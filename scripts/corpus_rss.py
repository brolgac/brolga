#!/usr/bin/env python3
"""Compare the peak RSS of corpus programs between two corpus_run outputs.

corpus_run keeps every native binary it built under DIR/work/<source>/<run>/bin. For each program
that passed in both outputs, this runs each binary once more under the measuring helper, in a
container locked down as corpus_run's sandbox is (no network, read-only root, no capabilities, no
new privileges, pid and memory limits, user 65534, a small tmpfs at /tmp, the work folder mounted
read-only as the working directory), RUNS times, and reports the median peak RSS and wall time for
both, flagging any program whose peak RSS grows by more than the threshold. Peak RSS of a
2–3 MB program varies by about half a megabyte from run to run, so a single run is not enough;
passing the same folder twice measures that noise.

usage: corpus_rss.py BEFORE_DIR AFTER_DIR --out DIR [--threshold PERCENT] [--runs N]
"""

import argparse
import json
import pathlib
import statistics
import subprocess
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import corpus_run  # noqa: E402
import native_image_compare as nic  # noqa: E402


def measure(helper, work, out, name, args, runs):
    """Runs work/bin `runs` times; returns the median (peak MB, wall ms) and the stdout bytes, or
    None if it timed out."""
    result_dir = nic.writable_folder(out / name)
    container = f"jcl-rss-{name}"
    cmd = ["docker", "run", "--rm", "--name", container, "--init", "--network", "none", "--read-only",
           "--cap-drop", "ALL", "--security-opt", "no-new-privileges", "--pids-limit", corpus_run.SANDBOX_PIDS,
           "--memory", corpus_run.SANDBOX_MEMORY, "--cpuset-cpus", nic.RUN_CORE, "--user", "65534:65534",
           "--tmpfs", f"/tmp:rw,noexec,nosuid,nodev,size={corpus_run.SANDBOX_TMPFS}",
           "-v", f"{work}:/work:ro", "-v", f"{result_dir}:/out", "-v", f"{helper}:/measure:ro",
           "-w", "/work", "--entrypoint", "/measure", corpus_run.IMAGE,
           "0", str(runs), "/out/stdout", "/out/runs.json", "/work/bin", *args]
    try:
        subprocess.run(cmd, stdin=subprocess.DEVNULL, capture_output=True,
                       timeout=corpus_run.RUN_TIMEOUT_SECONDS * runs)
    except subprocess.TimeoutExpired:
        subprocess.run(["docker", "kill", container], capture_output=True)
        return None
    samples = [json.loads(line) for line in (result_dir / "runs.json").read_text().splitlines()]
    return (statistics.median(s["maxrss_kb"] for s in samples) / 1024,
            statistics.median(s["wall"] for s in samples) * 1000, (result_dir / "stdout").read_bytes())


def passing(summary_dir):
    summary = json.loads((summary_dir / "summary.json").read_text())
    return {(r["source"], r["name"]): r for r in summary["results"] if r["outcome"] == "pass"}


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("before", type=pathlib.Path)
    parser.add_argument("after", type=pathlib.Path)
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--threshold", type=float, default=10.0)
    parser.add_argument("--runs", type=int, default=5)
    args = parser.parse_args()
    out = args.out.resolve()
    out.mkdir(parents=True)
    helper = out / "measure"
    subprocess.run(["cc", "-static", "-O2", "-o", str(helper), str(nic.HERE / "measure.c")], check=True)

    before, after = passing(args.before.resolve()), passing(args.after.resolve())
    rows = []
    for i, key in enumerate(sorted(before.keys() & after.keys())):
        source, name = key
        measured = []
        for label, root in (("before", args.before.resolve()), ("after", args.after.resolve())):
            measured.append(measure(helper, root / "work" / source / name, out, f"{i}-{label}", before[key]["args"],
                                    args.runs))
        if None in measured:
            rows.append({"source": source, "name": name, "timed_out": True})
            continue
        (b_mb, b_ms, b_out), (a_mb, a_ms, a_out) = measured
        rows.append({"source": source, "name": name, "before_mb": b_mb, "after_mb": a_mb,
                     "before_ms": b_ms, "after_ms": a_ms, "same_stdout": b_out == a_out,
                     "growth_pct": 100 * (a_mb / b_mb - 1)})
    (out / "rss.json").write_text(json.dumps(rows, indent=1) + "\n")
    flagged = [r for r in rows if r.get("growth_pct", 0) > args.threshold]
    lines = [f"{len(rows)} programs passed in both runs; {len(flagged)} grew by more than {args.threshold:g}%.", "",
             "| Program | Before MB | After MB | Change | Before ms | After ms | Same stdout |",
             "| --- | ---: | ---: | ---: | ---: | ---: | --- |"]
    for r in sorted(rows, key=lambda r: -r.get("growth_pct", 0)):
        if r.get("timed_out"):
            lines.append(f"| {r['source']}/{r['name']} | timed out | | | | | |")
            continue
        lines.append(f"| {r['source']}/{r['name']} | {r['before_mb']:.1f} | {r['after_mb']:.1f} | "
                     f"{r['growth_pct']:+.1f}% | {r['before_ms']:.0f} | {r['after_ms']:.0f} | {r['same_stdout']} |")
    (out / "rss.md").write_text("\n".join(lines) + "\n")
    print("\n".join(lines[:1] + [f"  {r['source']}/{r['name']} {r['growth_pct']:+.1f}%" for r in flagged]))


if __name__ == "__main__":
    main()
