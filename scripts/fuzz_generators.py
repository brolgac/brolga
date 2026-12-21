#!/usr/bin/env python3
"""Run several fuzz generator versions against one compiler, splitting a time window between them.

The crate holds only the newest generator. For each version asked for, this:
  1. builds brolga-fuzz from this checkout's working tree. For an older version than the working
     tree's, it first puts in the generator files (crates/brolga-fuzz/src/program.rs and
     program/) of the last commit in HEAD's history that has that version;
  2. checks the binary with `brolga-fuzz version`;
  3. runs it with `--minutes` set to its share of the window, in its own folder.

Versions run one after another, each with every job. A folder resumes: run the same command again
and each version continues from its finished seeds for another share of the window.

usage: fuzz_generators.py run --brolgac BIN --stdlib DIR --out DIR --minutes M
                              [--generators 9,10,11,12] [--jobs J] [--from S] [--small]
                              [--brolgac-arg ARG]...
       fuzz_generators.py versions      the commit each older generator builds from
       fuzz_generators.py selftest

Output:
  DIR/bin/gen-<v>/brolga-fuzz   one binary per version, reused by a resumed run
  DIR/gen-<v>/                  that version's brolga-fuzz output folder
  DIR/findings.tsv              every version's findings.tsv, one header
"""

import argparse
import pathlib
import shutil
import subprocess
import sys
import tempfile

sys.dont_write_bytecode = True

REPO = pathlib.Path(__file__).resolve().parent.parent
PROGRAM = "crates/brolga-fuzz/src/program.rs"
PROGRAM_DIR = "crates/brolga-fuzz/src/program"
VERSION_LINE = "pub const GENERATOR_VERSION: u32 = "
# Seeds per version; the deadline ends a run long before.
SEEDS = 1_000_000_000


def git(*args, text=True):
    done = subprocess.run(["git", "-C", str(REPO), *args], capture_output=True, text=text)
    if done.returncode != 0:
        stderr = done.stderr if text else done.stderr.decode(errors="replace")
        sys.exit(f"git {' '.join(args)}: {stderr.strip()}")
    return done.stdout


def version_in(source):
    """The generator version a program.rs declares."""
    for line in source.splitlines():
        if line.startswith(VERSION_LINE):
            return int(line[len(VERSION_LINE):].rstrip(";"))
    raise ValueError("no GENERATOR_VERSION line")


def last_commits(changes, head):
    """For `changes`, the commits that set each version, newest first as `(commit, version)`,
    the last commit that still has each version: HEAD for the newest, and otherwise the parent
    of the commit that set the next one."""
    result = {}
    newer = None
    for commit, version in changes:
        result.setdefault(version, head if newer is None else f"{newer}^")
        newer = commit
    return result


def versions():
    """Each generator version in HEAD's history and the last commit that has it."""
    head = git("rev-parse", "HEAD").strip()
    commits = git("log", "--format=%H", f"-G{VERSION_LINE}", "HEAD", "--", PROGRAM).split()
    changes = [(c, version_in(git("show", f"{c}:{PROGRAM}"))) for c in commits]
    return {v: git("rev-parse", c).strip() for v, c in last_commits(changes, head).items()}


def extract(commit, paths, into):
    """Writes `paths` as they are at `commit` under `into`."""
    archive = git("archive", "--format=tar", commit, *paths, text=False)
    # -m: the files get the time of extraction. With their commit times cargo could take an
    # older generator's sources for unchanged.
    subprocess.run(["tar", "-x", "-m", "-C", str(into)], input=archive, check=True)


def build(version, commit, out):
    """Builds brolga-fuzz for `version` into DIR/bin/gen-<v>/ unless it is there. With `commit`,
    the generator files come from that commit; without, from the working tree."""
    binary = out / "bin" / f"gen-{version}" / "brolga-fuzz"
    if not binary.exists():
        src = out / "bin" / "src"
        if src.exists():
            shutil.rmtree(src)
        shutil.copytree(REPO, src, symlinks=True,
                        ignore=shutil.ignore_patterns("target", ".git", ".claude", "reports"))
        if commit:
            (src / PROGRAM).unlink()
            shutil.rmtree(src / PROGRAM_DIR)
            # Older generators may have no program/ folder.
            present = git("ls-tree", "--name-only", commit, PROGRAM, PROGRAM_DIR).split()
            extract(commit, present, src)
        # One target folder per version, so no build can reuse another version's artifacts.
        target = out / "bin" / f"gen-{version}" / "target"
        built = subprocess.run(["cargo", "build", "--release", "-q", "-p", "brolga-fuzz",
                                "--target-dir", str(target)], cwd=src)
        if built.returncode != 0:
            origin = commit[:10] if commit else "the working tree"
            sys.exit(f"generator {version} from {origin} does not build with this driver")
        shutil.copy2(target / "release" / "brolga-fuzz", binary)
        shutil.rmtree(target)
        shutil.rmtree(src)
    said = subprocess.run([str(binary), "version"], check=True, capture_output=True, text=True)
    if said.stdout.strip() != str(version):
        sys.exit(f"{binary} says generator {said.stdout.strip()}, not {version}")
    return binary


def merge_findings(files):
    """One findings.tsv from several, with the first file's header."""
    header, lines = None, []
    for f in files:
        text = f.read_text().splitlines(keepends=True) if f.exists() else []
        if text:
            header = header or text[0]
            lines.extend(text[1:])
    return (header or "") + "".join(lines)


def run(args):
    current = version_in((REPO / PROGRAM).read_text())
    found = {v: c for v, c in versions().items() if v < current}
    known = sorted([*found, current])
    wanted = [int(v) for v in args.generators.split(",")] if args.generators else known
    missing = [v for v in wanted if v not in known]
    if missing:
        sys.exit(f"no generator {missing} in the working tree or HEAD's history; known: {known}")
    out = pathlib.Path(args.out).resolve()
    binaries = {v: build(v, found.get(v), out) for v in wanted}
    share = args.minutes / len(wanted)
    for v in wanted:
        cmd = [str(binaries[v]), "run", "--brolgac", args.brolgac, "--stdlib", args.stdlib,
               "--out", str(out / f"gen-{v}"), "--from", str(args.from_), "--seeds", str(SEEDS),
               "--jobs", str(args.jobs), "--minutes", str(share)]
        if args.small:
            cmd.append("--small")
        for a in args.brolgac_arg:
            cmd += ["--brolgac-arg", a]
        origin = found[v][:10] if v in found else "the working tree"
        print(f"generator {v} from {origin}, {share:g} minutes", flush=True)
        subprocess.run(cmd, check=True)
    merged = merge_findings([out / f"gen-{v}" / "findings.tsv" for v in wanted])
    (out / "findings.tsv").write_text(merged)
    print(f"{max(merged.count(chr(10)) - 1, 0)} failing seeds; {out / 'findings.tsv'}")


def selftest():
    changes = [("c11", 11), ("c10", 10), ("c9", 9), ("c5", 5)]
    assert last_commits(changes, "head") == {11: "head", 10: "c11^", 9: "c10^", 5: "c9^"}
    assert version_in("x\npub const GENERATOR_VERSION: u32 = 11;\ny") == 11
    with tempfile.TemporaryDirectory() as tmp:
        tmp = pathlib.Path(tmp)
        (tmp / "a.tsv").write_text("seed\tgenerator\n1\t9\n")
        (tmp / "b.tsv").write_text("seed\tgenerator\n")
        (tmp / "c.tsv").write_text("seed\tgenerator\n7\t11\n8\t11\n")
        files = [tmp / "a.tsv", tmp / "b.tsv", tmp / "missing.tsv", tmp / "c.tsv"]
        assert merge_findings(files) == "seed\tgenerator\n1\t9\n7\t11\n8\t11\n"
        assert merge_findings([tmp / "missing.tsv"]) == ""
    print("fuzz_generators selftest: ok")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    r = sub.add_parser("run")
    r.add_argument("--brolgac", required=True)
    r.add_argument("--stdlib", required=True)
    r.add_argument("--out", required=True)
    r.add_argument("--minutes", type=float, required=True)
    r.add_argument("--generators", help="comma-separated versions; default every version in history")
    r.add_argument("--jobs", type=int, default=24)
    r.add_argument("--from", dest="from_", type=int, default=0)
    r.add_argument("--small", action="store_true")
    r.add_argument("--brolgac-arg", action="append", default=[])
    sub.add_parser("versions")
    sub.add_parser("selftest")
    args = parser.parse_args()
    if args.command == "run":
        run(args)
    elif args.command == "versions":
        for v, c in sorted(versions().items()):
            print(f"{v}\t{c}")
    else:
        selftest()


if __name__ == "__main__":
    main()
