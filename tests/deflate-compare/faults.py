#!/usr/bin/env python3
"""Run five independent native-boundary mistakes in a copied working tree.

usage: faults.py EMPTY_WORKDIR
Run through job --count. A compiler failure is not a caught mistake.
"""
import os
from pathlib import Path
import shutil
import subprocess
import sys

REPO = Path(__file__).resolve().parents[2]
RELATIVE = "crates/brolga-rt/src/deflate.rs"
TEST = "deflate::tests::entry_clears_borrows_and_reports_counts_and_reset"


def main():
    work = Path(sys.argv[1]).resolve()
    source = work / "source"
    source.mkdir()
    names = subprocess.check_output(["git", "ls-files", "--cached", "--others", "--exclude-standard"], cwd=REPO).decode().splitlines()
    for name in names:
        original = REPO / name
        if original.is_file():
            target = source / name
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(original, target)
    path = source / RELATIVE
    original = path.read_text()
    production = original.split("#[cfg(test)]", 1)[0]
    counts = 'i32::try_from((*stream).avail_in).expect("remaining input fits i32");'
    size = 'size_of::<Holder>() + 63 + arena.requested'
    mistakes = [
        ("retained-input-pointer", '(*stream).next_in = ptr::null();', '/* retain input pointer */'),
        ("wrong-input-count", counts, counts.replace(';', ' + 1;')),
        ("finish-as-no-flush", 'let result = deflate(stream, flush);', 'let result = deflate(stream, Z_NO_FLUSH);'),
        ("forgotten-reset", 'let mut result = deflateReset(stream);', 'let mut result = Z_OK;'),
        ("short-storage", size, size + ' / 2'),
    ]
    env = dict(os.environ, CARGO_TARGET_DIR=str(work / "target"))
    missed = []
    for name, before, after in mistakes:
        if production.count(before) != (2 if name == "retained-input-pointer" else 1):
            raise AssertionError(f"{name}: expected one production match, got {production.count(before)}")
        try:
            path.write_text(original.replace(before, after, 1))
            result = subprocess.run(["cargo", "test", "--offline", "-p", "brolga-rt", "--lib", TEST, "--", "--exact", "--nocapture"],
                                    cwd=source, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
            (work / (name + ".txt")).write_text(result.stdout)
            caught = result.returncode != 0 and "running 1 test" in result.stdout and "FAILED" in result.stdout
            print(f"{name}: {'caught' if caught else 'NOT CAUGHT'} (exit {result.returncode})", flush=True)
            if not caught:
                missed.append(name)
        finally:
            path.write_text(original)
    return bool(missed)


if __name__ == "__main__":
    sys.exit(main())
