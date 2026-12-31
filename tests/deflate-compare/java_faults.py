#!/usr/bin/env python3
"""Plant Java coordination mistakes in copied libraries, never in the working tree.

Run through job --count after a release compiler/runtime build. Compilation failures do not
count as detections. Each library index is written by the compiler's own frontend API.
"""
import os
from pathlib import Path
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
COMPILER = Path(os.environ.get("BROLGAC", str(Path(os.environ.get("CARGO_TARGET_DIR", ROOT / "target")) / "release/brolgac"))).resolve()


def run(argv, log, **kwargs):
    result = subprocess.run([str(x) for x in argv], stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, text=True, **kwargs)
    log.write_text(result.stdout)
    return result


def main():
    work = Path(sys.argv[1]).resolve()
    classes = work / "classes"
    classes.mkdir()
    fixtures = ["DeflaterBoundaries", "DeflaterLongTurns"]
    subprocess.run(["javac", "-proc:none", "-d", str(classes)] +
                   [str(ROOT / "tests/fixtures" / (name + ".java")) for name in fixtures], check=True)
    # Ensures the default library matches the release compiler and current Java sources.
    subprocess.run([str(COMPILER), "-cp", str(classes), "--main=DeflaterBoundaries",
                    "-o", str(work / "control")], check=True)
    oracle = run(["java", "-cp", classes, "DeflaterBoundaries"], work / "jvm-control.txt")
    control = run([work / "control"], work / "native-control.txt")
    assert oracle.returncode == control.returncode == 0 and oracle.stdout == control.stdout, "control must pass"
    reindex = work / "reindex"
    release = COMPILER.parent
    frontends = list(release.glob("build/brolga-frontend/*/out/libbrolga_frontend*.rlib"))
    frontends += list(release.glob("deps/libbrolga_frontend*.rlib"))
    frontend = max(frontends, key=lambda path: path.stat().st_mtime_ns)
    index_source = work / "reindex.rs"
    index_source.write_text('use std::path::{Path, PathBuf};\nfn collect(folder: &Path, classes: &mut Vec<PathBuf>) {\n    for entry in std::fs::read_dir(folder).expect("library folder").flatten() {\n        let path = entry.path();\n        if path.is_dir() { collect(&path, classes); }\n        else if path.extension().is_some_and(|e| e == "class") { classes.push(path); }\n    }\n}\nfn main() {\n    let folder = PathBuf::from(std::env::args_os().nth(1).expect("library folder argument"));\n    let mut classes = Vec::new(); collect(&folder, &mut classes); classes.sort();\n    brolga_frontend::index::write_index(&folder, &classes).expect("write compiler\'s own index");\n    println!("indexed {} classes", classes.len());\n}\n')
    argv = ["rustc", "--edition=2024", "--crate-name=deflate_reindex",
            str(index_source), "--extern", "brolga_frontend=" + str(frontend),
            "-o", str(reindex)]
    argv += ["-L", "dependency=" + str(release / "deps")]
    for out in release.glob("build/*/*/out"):
        argv += ["-L", "dependency=" + str(out)]
    subprocess.run(argv, check=True)
    original = (ROOT / "jstdlib/brolga/internal/ZipCompressor.java").read_text()
    cases = [
        ("3-dictionary-checksum-offset", "off + at, n", "off, n", "DeflaterBoundaries"),
        ("4-dictionary-front-for-tail", "off + len - tail, history", "off, history", "DeflaterBoundaries"),
        ("5-final-block-flush", "finalPiece || last ? flush : 0", "finalPiece ? flush : 0", "DeflaterBoundaries"),
        ("6-duplicate-flush", "return run(false, flush, level, strategy);",
         "int result = run(false, flush, level, strategy); if (flush == 2 || flush == 3) { "
         "run(false, 0, level, strategy); result = run(false, flush, level, strategy); } return result;",
         "DeflaterBoundaries"),
        ("7-lost-pending-level", "result = run(true, 0, nextLevel, requestedStrategy);",
         "result = run(true, 0, nextLevel, requestedStrategy); if (result == Z_BUF_ERROR) result = Z_OK;",
         "DeflaterBoundaries"),
        ("8-full-output-delays-params", "if (availIn != 0) return Z_BUF_ERROR;",
         "if (availIn != 0 || availOut == 0) return Z_BUF_ERROR;", "DeflaterBoundaries"),
        ("9-dictionary-without-turns", "at += n; giveTurn();", "at += n;", "DeflaterLongTurns"),
        ("9-copy-back-without-turns", "destination += chunk.length; if (turns) deadline = giveTurn(deadline);",
         "destination += chunk.length;", "DeflaterLongTurns"),
    ]
    missed = []
    for name, before, after, fixture in cases:
        assert original.count(before) == 1, (name, original.count(before))
        library = work / name / "stdlib"
        library.parent.mkdir()
        shutil.copytree(release / "stdlib", library)
        source = library / "brolga/internal/ZipCompressor.java"
        source.write_text(original.replace(before, after, 1))
        built = run(["javac", "-proc:none", "--release", "25", "--patch-module",
                     "java.base=" + str(library), "-d", library, source], library.parent / "javac.txt")
        if built.returncode:
            raise AssertionError(name + ": Java compile failure is not a caught mistake")
        subprocess.run([str(reindex), str(library)], check=True, stdout=subprocess.DEVNULL)
        exe = library.parent / "program"
        built = run([COMPILER, "-cp", classes, "--stdlib=" + str(library), "--main=" + fixture,
                     "-o", exe], library.parent / "compile.txt")
        if built.returncode:
            raise AssertionError(name + ": native compile failure is not a caught mistake")
        result = run([exe], library.parent / "execution.txt", timeout=120)
        caught = result.returncode != 0 and "AssertionError" in result.stdout
        # A missing final-block flush is reported as InternalError by the public API.
        caught |= name.startswith("5-") and result.returncode != 0 and "InternalError" in result.stdout
        caught |= fixture == "DeflaterBoundaries" and result.returncode == 0 and result.stdout != oracle.stdout
        print(name + (": caught" if caught else ": NOT CAUGHT"), flush=True)
        if not caught:
            missed.append(name)
    return bool(missed)


if __name__ == "__main__":
    sys.exit(main())
