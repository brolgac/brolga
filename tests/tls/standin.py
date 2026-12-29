#!/usr/bin/env python3
"""Builds the OpenSSL stand-in and its driver, runs random sequences and shortens a failing one.

standin.py --minutes 60 --jobs 8             random sequences, a new range for each job
standin.py --each                            each library call of the fixed scripts fails once
standin.py --replay SEED [--drop ...]        one sequence, with its trace
standin.py --shrink SEED                     the shortest form of a failing sequence found

brolgac is taken from --brolgac, else from the release folder of $CARGO_TARGET_DIR or target/.
The same seed gives the same sequence in the same build of the driver.
"""

import argparse
import os
import pathlib
import re
import shutil
import subprocess
import sys
import tempfile

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parents[1]


def run(command, **options):
    subprocess.run(command, check=True, **options)


def build(folder, brolgac, library):
    """The stand-in under both names, and the driver as a native program."""
    sim = folder / "sim"
    classes = folder / "classes"
    sim.mkdir(parents=True, exist_ok=True)
    shutil.rmtree(classes, ignore_errors=True)
    run(["cc", "-shared", "-fPIC", "-O2", "-Wall", "-Wextra", "-Werror", str(HERE / "standin.c"),
         "-o", str(sim / "libssl.so.4"), "-lpthread"])
    shutil.copy(sim / "libssl.so.4", sim / "libcrypto.so.4")
    run(["javac", "-proc:none", "-nowarn", "-d", str(classes), str(HERE / "TlsStandIn.java")],
        stderr=subprocess.DEVNULL)
    if library is None:
        library = folder / "stdlib"
        shutil.rmtree(library, ignore_errors=True)
        run([brolgac, f"--build-stdlib={library}"], stdout=subprocess.DEVNULL)
    run([brolgac, "-cp", str(classes), f"--stdlib={library}", "--main=TlsStandIn",
         "-o", str(folder / "driver")])


class Driver:
    def __init__(self, folder):
        self.program = str(folder / "driver")
        self.environment = dict(os.environ, LD_LIBRARY_PATH=str(folder / "sim"))

    def command(self, *arguments):
        # A core limit of one byte skips the core pipe on an abort.
        limit = ["prlimit", "--core=1:1"] if shutil.which("prlimit") else []
        return limit + [self.program, *arguments]

    def run(self, *arguments, timeout=None):
        try:
            done = subprocess.run(self.command(*arguments), env=self.environment, timeout=timeout,
                                  capture_output=True, text=True, errors="replace")
        except subprocess.TimeoutExpired:
            return 124, "", "no end"
        return done.returncode, done.stdout, done.stderr


def signature(output):
    """What failed, without the numbers, so that a shorter sequence can be matched to it."""
    for line in output.splitlines():
        if "no violation" in line:
            continue
        if line.startswith(("seed ", "violation", "stand-in:", "Deadlock", "Exception")):
            return re.sub(r"\d+", "N", line.split(": ", 2)[-1])[:60]
    return None


def ranges(numbers):
    """1,2,3,7 as 1-3,7."""
    spans = []
    for n in sorted(numbers):
        if spans and spans[-1][1] == n - 1:
            spans[-1][1] = n
        else:
            spans.append([n, n])
    return ",".join(str(a) if a == b else f"{a}-{b}" for a, b in spans)


def shrink(driver, seed):
    def attempt(drop, mute, transport):
        arguments = ["replay", "--seed", str(seed)]
        for flag, chosen in (("--drop", drop), ("--mute", mute), ("--mute-transport", transport)):
            if chosen:
                arguments += [flag, ranges(chosen)]
        status, out, err = driver.run(*arguments, timeout=60)
        return status, out + err, arguments

    status, output, arguments = attempt(set(), set(), set())
    if status == 0:
        print(f"seed {seed} does not fail")
        return
    wanted = signature(output)
    counts = re.search(r"actions (\d+) decisions (\d+) transport (\d+)", output)
    # A process that aborted printed no counts; these cover any sequence.
    totals = [int(n) for n in counts.groups()] if counts else [14, 400, 400]
    chosen = [set(), set(), set()]
    for which, total in enumerate(totals):
        size = max(total // 2, 1)
        while total and size:
            for first in range(0, total, size):
                trial = [set(c) for c in chosen]
                trial[which] |= set(range(first, first + size))
                status, output, _ = attempt(*trial)
                if status != 0 and signature(output) == wanted:
                    chosen = trial
            size //= 2
    status, output, arguments = attempt(*chosen)
    print("shortest found:", " ".join(arguments))
    _, out, err = driver.run(*arguments, "--trace", timeout=60)
    print(out + err)


def random_runs(driver, minutes, jobs, seed):
    running = []
    for job in range(jobs):
        log = tempfile.TemporaryFile("w+")
        command = driver.command("random", "--seed", str(seed + job), "--step", str(jobs),
                                 "--seconds", str(max(1, int(minutes * 60))))
        running.append((subprocess.Popen(command, env=driver.environment, stdout=log,
                                         stderr=subprocess.STDOUT, text=True), log))
    sequences = calls = 0
    failures = []
    for process, log in running:
        status = process.wait()
        log.seek(0)
        output = log.read()
        done = re.search(r"random: (\d+) sequences", output)
        made = re.search(r"library calls (\d+)", output)
        if status == 0 and done and made:
            sequences += int(done[1])
            calls += int(made[1])
        else:
            failures.append(output)
    print(f"{sequences} sequences and {calls} library calls in the jobs that ended clean; "
          f"{len(failures)} of {jobs} jobs failed; first seed {seed}")
    for output in failures:
        print(output[-3000:])
        found = re.search(r"seed (\d+)", output)
        if found:
            shrink(driver, int(found[1]))
    return 1 if failures else 0


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawTextHelpFormatter)
    parser.add_argument("--minutes", type=float, default=1)
    parser.add_argument("--jobs", type=int, default=1)
    parser.add_argument("--seed", type=int, default=1)
    parser.add_argument("--each", action="store_true")
    parser.add_argument("--replay", type=int)
    parser.add_argument("--shrink", type=int)
    parser.add_argument("--drop")
    parser.add_argument("--mute")
    parser.add_argument("--mute-transport")
    parser.add_argument("--brolgac")
    parser.add_argument("--stdlib", type=pathlib.Path, help="a built standard library to use")
    parser.add_argument("--out", type=pathlib.Path, help="keep what is built in this folder")
    options = parser.parse_args()
    target = pathlib.Path(os.environ.get("CARGO_TARGET_DIR", ROOT / "target"))
    brolgac = options.brolgac or str(target / "release" / "brolgac")
    with tempfile.TemporaryDirectory() as scratch:
        folder = options.out.resolve() if options.out else pathlib.Path(scratch)
        build(folder, brolgac, options.stdlib)
        driver = Driver(folder)
        if options.shrink is not None:
            shrink(driver, options.shrink)
            return 0
        if options.each:
            arguments = ["each", "--print"]
        elif options.replay is not None:
            arguments = ["replay", "--seed", str(options.replay), "--trace"]
            for flag in ("drop", "mute", "mute_transport"):
                if getattr(options, flag):
                    arguments += ["--" + flag.replace("_", "-"), getattr(options, flag)]
        else:
            return random_runs(driver, options.minutes, options.jobs, options.seed)
        return subprocess.run(driver.command(*arguments), env=driver.environment).returncode


if __name__ == "__main__":
    sys.exit(main())
