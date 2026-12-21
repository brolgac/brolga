#!/usr/bin/env python3
"""Compare brolgac builds from several source trees on the same programs, in one session.

Each tree is built in release mode into its own target folder, with its own standard library.
Every program is compiled once with javac, run once on `java` for a reference output, then
compiled by each build and run in corpus_run's locked-down container pinned to one core, as
native_image_compare does: RUNS timed runs after WARMUP warm-ups, median wall time, peak RSS, and
stdout checked against `java`. With --callgrind, each build of each named program also runs once
under callgrind in the same container, which reports total instructions and, for each function
named, its inclusive instructions and call count. With --cache-sim, callgrind also simulates the
caches and reports L1 and last-level data misses, reads and writes apart.

Builds that name the same tree share one compiler. --brolgac-arg NAME=ARG adds ARG to build NAME's
brolgac command, so one tree can be compared under different compiler options, for example
--build slab=. --build region=. --brolgac-arg region=--collector --brolgac-arg region=mark-region.

usage: compare_builds.py --out DIR --cache DIR --build NAME=TREE [--build NAME=TREE ...]
                         [--brolgac-arg NAME=ARG ...] [--only PROGRAM ...] [--runs N] [--warmup N]
                         [--callgrind PROGRAM ...] [--functions NAME ...] [--cache-sim]

DIR must not exist yet. The first build is the baseline for the change column.
Output: DIR/results.json, DIR/results.md, DIR/<program>/ (binaries, logs, callgrind output).
"""

import argparse
import hashlib
import json
import os
import pathlib
import re
import shutil
import statistics
import subprocess
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import corpus_lib  # noqa: E402
import native_image_compare as nic  # noqa: E402

PROGRAMS = nic.PROGRAMS + [
    nic.Program("early-peak", "live set peaks early, then stays small", "tests/benchmarks/BenchEarlyPeak.java", (),
                nic.build_simple(lambda ctx: [nic.REPO / "tests" / "benchmarks" / "BenchEarlyPeak.java"],
                                 "BenchEarlyPeak")),
]
VALGRIND_MOUNTS = ["/usr/bin/valgrind", "/usr/bin/valgrind.bin", "/usr/libexec/valgrind"]


def build_tree(name, tree, out):
    """Builds one tree's compiler and runtime and its standard library, in folders named after `name`."""
    target = out / f"target-{name}"
    env = {**os.environ, "CARGO_TARGET_DIR": str(target)}
    subprocess.run(["nice", "-n", "10", "cargo", "build", "--release", "-q", "-p", "brolgac", "-p", "brolga-rt"],
                   cwd=tree, env=env, check=True)
    release = target / "release"
    stdlib = out / f"stdlib-{name}"
    subprocess.run([str(release / "brolgac"), "--build-stdlib", str(stdlib)], check=True, capture_output=True)
    return {"brolgac": release / "brolgac", "runtime": release / "libbrolga_rt.a", "stdlib": stdlib}


def compile_program(ctx, build, built, work):
    binary = work / f"{build['name']}.bin"
    nic.measure_host(ctx.helper, [str(build["brolgac"]), "--no-project", "--stdlib", str(build["stdlib"]), str(built.classes),
                                  "--main", built.main, "-o", str(binary), "--runtime", str(build["runtime"]),
                                  *build["args"]],
                     work, f"{build['name']}-build")
    return binary


def timed_runs(ctx, work, label, binary, args):
    """Runs a native binary in the container and summarizes its runs."""
    out = nic.writable_folder(work / f"{label}-run")
    cmd = ["docker", "run", "--rm", "--init", "--network", "none", "--read-only", "--cap-drop", "ALL",
           "--security-opt", "no-new-privileges", "--pids-limit", nic.RUN_PIDS, "--memory", nic.RUN_MEMORY,
           "--cpuset-cpus", nic.RUN_CORE, "--user", "65534:65534",
           "-v", f"{out}:/out", "-v", f"{ctx.helper}:/measure:ro", "-v", f"{binary}:/program:ro",
           "-w", "/out", "--entrypoint", "/measure", nic.RUN_IMAGE,
           str(ctx.warmup), str(ctx.runs), "/out/stdout", "/out/runs.json", "/program", *args]
    with open(work / f"{label}-run.log", "w") as log:
        status = subprocess.run(cmd, stdout=log, stderr=subprocess.STDOUT).returncode
    samples = [json.loads(line) for line in (out / "runs.json").read_text().splitlines()]
    if status != 0:
        raise SystemExit(f"{label} failed, see {work / f'{label}-run.log'}")
    walls = sorted(s["wall"] * 1000 for s in samples)
    return {
        "median_ms": statistics.median(walls),
        "p25_ms": walls[len(walls) // 4],
        "p75_ms": walls[3 * len(walls) // 4],
        "peak_mb": max(s["maxrss_kb"] for s in samples) / 1024,
        "sys_ms": statistics.median(s["sys"] for s in samples) * 1000,
        "stdout_md5": hashlib.md5((out / "stdout").read_bytes()).hexdigest(),
    }


CACHE_EVENTS = ["D1mr", "D1mw", "DLmr", "DLmw"]


def callgrind(ctx, work, label, binary, args, functions, cache_sim):
    """Runs a binary once under callgrind in the container; returns instruction counts, and data
    cache misses when `cache_sim` is set."""
    out = nic.writable_folder(work / f"{label}-cg")
    mounts = [arg for m in VALGRIND_MOUNTS for arg in ("-v", f"{m}:{m}:ro")]
    cmd = ["docker", "run", "--rm", "--init", "--network", "none", "--read-only", "--cap-drop", "ALL",
           "--security-opt", "no-new-privileges", "--pids-limit", nic.RUN_PIDS, "--memory", nic.RUN_MEMORY,
           "--cpuset-cpus", nic.RUN_CORE, "--user", "65534:65534", "--tmpfs", "/tmp",
           "-v", f"{out}:/out", "-v", f"{binary}:/program:ro", *mounts, "-w", "/out", nic.RUN_IMAGE,
           "sh", "-c", f"valgrind --tool=callgrind --vgdb=no --cache-sim={'yes' if cache_sim else 'no'} "
                       "--callgrind-out-file=/out/cg.out /program \"$@\" > /dev/null && chmod 644 /out/cg.out",
           "sh", *args]
    subprocess.run(cmd, check=True, capture_output=True)
    profile = out / "cg.out"
    annotated = subprocess.run(["callgrind_annotate", "--show=Ir", "--inclusive=yes", "--threshold=100",
                                str(profile)], capture_output=True, text=True, check=True).stdout
    total = int(re.search(r"([\d,]+) \([^)]*\)\s+PROGRAM TOTALS", annotated)[1].replace(",", ""))
    result = {"instructions": total, "functions": {}}
    if cache_sim:
        totals = subprocess.run(["callgrind_annotate", f"--show={','.join(CACHE_EVENTS)}", "--threshold=100",
                                 str(profile)], capture_output=True, text=True, check=True).stdout
        line = re.search(r"^(.*)PROGRAM TOTALS", totals, re.M)[1]
        counts = [int(n.replace(",", "")) for n in re.findall(r"([\d,]+) \(", line)]
        assert len(counts) == len(CACHE_EVENTS), line
        result["cache"] = dict(zip(CACHE_EVENTS, counts))
    inclusive = {}
    for line in annotated.splitlines():
        # The file prefix (`???:` or `path:`) has no colon of its own, so Rust paths stay whole.
        m = re.match(r"\s*([\d,]+) \([^)]*\)\s+(?:[^\s:]+:(?!:))?(\S.*?)(?: \[.*\])?$", line)
        if m:
            inclusive.setdefault(m[2], int(m[1].replace(",", "")))
    calls = call_counts(profile.read_text(errors="replace"))
    for fn in functions:
        pattern = re.compile(rf"(^|::){re.escape(fn)}$")
        names = [n for n in inclusive if pattern.search(n)]
        if names:
            result["functions"][fn] = {"inclusive": sum(inclusive[n] for n in names),
                                       "calls": sum(calls.get(n, 0) for n in names)}
    return result


def call_counts(profile):
    """Calls received per function name, from a callgrind profile's `cfn=` and `calls=` lines."""
    names, counts, callee = {}, {}, None
    for line in profile.splitlines():
        m = re.match(r"c?fn=\((\d+)\)(?: (.*))?$", line)
        if m:
            if m[2] is not None:
                names[m[1]] = m[2]
            callee = names[m[1]] if line.startswith("cfn=") else None
            continue
        if line.startswith("calls=") and callee is not None:
            counts[callee] = counts.get(callee, 0) + int(line.split("=")[1].split()[0])
            callee = None
    return counts


def write_markdown(results, builds, path):
    base = builds[0]
    lines = ["| Program | Build | Median ms | p25–p75 | Change | Peak MB | sys ms | Matches java | Instructions "
             "| L1 read misses | L1 write misses |",
             "| --- | --- | ---: | --- | ---: | ---: | ---: | --- | ---: | ---: | ---: |"]
    for program, row in results.items():
        for name, r in row["builds"].items():
            change = "" if name == base else f"{100 * (r['median_ms'] / row['builds'][base]['median_ms'] - 1):+.1f}%"
            instructions = f"{r['callgrind']['instructions'] / 1e6:,.1f} M" if "callgrind" in r else ""
            cache = r.get("callgrind", {}).get("cache")
            misses = f"{cache['D1mr'] / 1e6:,.2f} M | {cache['D1mw'] / 1e6:,.2f} M" if cache else " | "
            lines.append(f"| {program} | {name} | {r['median_ms']:.1f} | {r['p25_ms']:.1f}–{r['p75_ms']:.1f} | "
                         f"{change} | {r['peak_mb']:.1f} | {r['sys_ms']:.1f} | {r['matches_java']} | {instructions} "
                         f"| {misses} |")
    for program, row in results.items():
        for name, r in row["builds"].items():
            for fn, f in r.get("callgrind", {}).get("functions", {}).items():
                per_call = f"{f['inclusive'] / f['calls']:.1f}" if f["calls"] else "n/a"
                lines.append(f"- {program} {name} `{fn}`: {f['inclusive'] / 1e6:,.1f} M inclusive, "
                             f"{f['calls']:,} calls, {per_call} per call")
    path.write_text("\n".join(lines) + "\n")


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--cache", type=pathlib.Path, required=True)
    parser.add_argument("--build", action="append", required=True, metavar="NAME=TREE")
    parser.add_argument("--brolgac-arg", action="append", default=[], metavar="NAME=ARG")
    parser.add_argument("--only", nargs="*", default=[p.name for p in PROGRAMS])
    parser.add_argument("--runs", type=int, default=30)
    parser.add_argument("--warmup", type=int, default=3)
    parser.add_argument("--callgrind", nargs="*", default=[])
    parser.add_argument("--functions", nargs="*", default=[])
    parser.add_argument("--cache-sim", action="store_true")
    args = parser.parse_args()
    unknown = set(args.only + args.callgrind) - {p.name for p in PROGRAMS}
    if unknown:
        raise SystemExit(f"unknown programs: {sorted(unknown)}")
    out = args.out.resolve()
    out.mkdir(parents=True)

    ctx = argparse.Namespace(cache=args.cache.resolve(),
                             warmup=args.warmup, runs=args.runs)
    ctx.helper = out / "measure"
    subprocess.run(["cc", "-static", "-O2", "-o", str(ctx.helper), str(nic.HERE / "measure.c")], check=True)
    ctx.jdk = pathlib.Path(shutil.which("java")).resolve().parents[1]
    ctx.jdk_conf = (ctx.jdk / "lib" / "jvm.cfg").resolve().parent
    ctx.annotations = out / "annotations"
    nic.javac(ctx.helper, out, "annotations", ["-d", str(ctx.annotations),
              *map(str, corpus_lib.java_files_under(nic.REPO / "tests" / "annotations"))])
    extra_args = {}
    for spec in args.brolgac_arg:
        name, _, arg = spec.partition("=")
        extra_args.setdefault(name, []).append(arg)
    names = [spec.partition("=")[0] for spec in args.build]
    if len(set(names)) != len(names) or set(extra_args) - set(names):
        raise SystemExit("build names must be distinct, and every --brolgac-arg must name a build")
    builds, trees = [], {}
    for spec in args.build:
        name, _, tree = spec.partition("=")
        tree = pathlib.Path(tree).resolve()
        if tree not in trees:
            trees[tree] = build_tree(name, tree, out)
        builds.append({"name": name, **trees[tree], "args": extra_args.get(name, [])})

    results = {}
    for program in [p for p in PROGRAMS if p.name in args.only]:
        work = out / program.name
        work.mkdir()
        built = program.build(work, ctx)
        reference = nic.run_in_container(ctx, built, work, "java", None, program.args, warmup=0, runs=1)
        row = {"java_md5": reference["stdout_md5"], "builds": {}}
        binaries = {b["name"]: compile_program(ctx, b, built, work) for b in builds}
        for b in builds:
            r = timed_runs(ctx, work, b["name"], binaries[b["name"]], program.args)
            r["matches_java"] = r["stdout_md5"] == reference["stdout_md5"]
            if program.name in args.callgrind:
                r["callgrind"] = callgrind(ctx, work, b["name"], binaries[b["name"]], program.args, args.functions,
                                           args.cache_sim)
            row["builds"][b["name"]] = r
            print(f"{program.name:13} {b['name']:10} {r['median_ms']:8.1f} ms [{r['p25_ms']:.1f}-{r['p75_ms']:.1f}]"
                  f"  peak {r['peak_mb']:5.1f} MB  sys {r['sys_ms']:4.1f}  match {r['matches_java']}", flush=True)
        results[program.name] = row
    names = [b["name"] for b in builds]
    (out / "results.json").write_text(json.dumps(results, indent=1) + "\n")
    write_markdown(results, names, out / "results.md")
    print(f"wrote {out / 'results.md'}")


if __name__ == "__main__":
    main()
