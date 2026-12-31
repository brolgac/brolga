#!/usr/bin/env python3
"""Execute lifetime, callback, reset and scheduling regressions in copied libraries.

Also prove that disabling reuse fails the internal identity check. Run through the job queue
after a release build. No compilation failure counts as detecting a planted mistake.
"""
import os
from pathlib import Path
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
COMPILER = Path(os.environ["BROLGAC"]).resolve()


def run(argv, log, **kwargs):
    result = subprocess.run([str(x) for x in argv], text=True, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, **kwargs)
    log.write_text(result.stdout)
    return result


def lock_flush(source):
    source = source.replace("    static final int DEFAULT_SIZE", "    private final Object callbackLock = new Object();\n    static final int DEFAULT_SIZE", 1)
    start = source.index("    public void flush() throws IOException {") + len("    public void flush() throws IOException {")
    depth = 1
    end = start
    while depth:
        if source[end] == "{": depth += 1
        elif source[end] == "}": depth -= 1
        end += 1
    return source[:start] + " synchronized (callbackLock) {" + source[start:end - 1] + "} " + source[end - 1:]


def main():
    work = Path(sys.argv[1]).resolve()
    work.mkdir()
    classes = work / "classes"
    classes.mkdir()
    fixtures = ["DeflaterClones", "DeflaterCallbacks", "DeflaterReuse", "DeflaterBoundedSteps"]
    subprocess.run(["javac", "-proc:none", "-d", classes] +
                   [ROOT / "tests/fixtures" / (name + ".java") for name in fixtures] +
                   [ROOT / "tests/deflate-compare/CompareDeflate.java", ROOT / "tests/inflate-compare/Inputs.java"], check=True)
    helper = "brolga/internal/ZipCompressor.java"
    owner = "java/util/zip/Deflater.java"
    stream = "java/util/zip/DeflaterOutputStream.java"
    originals = {name: (ROOT / "jstdlib" / name).read_text() for name in (helper, owner, stream)}
    cases = [
        ("clone-lifetime", "DeflaterClones", {owner: originals[owner].replace("private final State state;", "private State state;").replace("state.stream = null;", "state = new State(null);")}),
        ("duplicate-release", "DeflaterClones", {owner: originals[owner].replace(
            "private final State state;", "private final State state;\n    private final ZipCompressor leased;").replace(
            "state = new State(ZipCompressor.acquire(level, strategy, nowrap));",
            "state = new State(ZipCompressor.acquire(level, strategy, nowrap)); leased = state.stream;").replace(
            "                ended.release();\n            }", "                ended.release();\n            } else { leased.release(); }")}),
        ("callback-lock", "DeflaterCallbacks", {stream: lock_flush(originals[stream])}),
        ("unfinished-reset", "DeflaterReuse", {helper: originals[helper].replace("if (finished) result = resetEngine", "if (true) result = resetEngine")}),
        ("bounded-step-turn", "DeflaterBoundedSteps", {helper: originals[helper].replace("boolean turns = availIn > 8192 || availOut > 65536;", "boolean turns = true;")}),
        ("reuse-disabled", "ReuseSlot", {helper: originals[helper].replace("found = slot == null ? null : slot.get();", "found = null;")}),
    ]
    # The compiler's index writer is built by java_faults.py, keeping this runner independent
    # of any hand-written library index format.
    reindex = Path(sys.argv[2]).resolve()
    missed = []
    for name, fixture, changes in [("control", "ReuseSlot", {})] + cases:
        library = work / name / "stdlib"
        library.parent.mkdir()
        shutil.copytree(COMPILER.parent / "stdlib", library)
        paths = []
        if fixture == "ReuseSlot":
            probe = library / "brolga/internal/ReuseSlot.java"
            shutil.copyfile(ROOT / "tests/deflate-compare/ReuseSlot.java", probe)
            paths.append(probe)
        for path, source in changes.items():
            assert source != originals[path], name
            target = library / path
            target.write_text(source)
            paths.append(target)
        if paths:
            result = run(["javac", "-proc:none", "--release", "25", "--patch-module",
                          "java.base=" + str(library), "-d", library] + paths, library.parent / "javac.txt")
            assert result.returncode == 0, name + ": compile failure is not a detection"
            subprocess.run([reindex, library], check=True, stdout=subprocess.DEVNULL)
        for test in ([fixture, "CompareDeflate"] if name == "unfinished-reset" else [fixture]):
            executable = library.parent / test
            result = run([COMPILER, "-cp", classes, "--stdlib=" + str(library), "--main=" + ("brolga.internal.ReuseSlot" if test == "ReuseSlot" else test),
                          "-o", executable], library.parent / (test + "-compile.txt"))
            assert result.returncode == 0, name + ": native compile failure is not a detection"
            argv = [executable]
            if test == "CompareDeflate": argv += ["random", library.parent / "records", "100", "934"]
            result = run(argv, library.parent / (test + "-execution.txt"), timeout=120)
            if name == "control":
                assert result.returncode == 0 and "slot used true" in result.stdout, "internal slot control failed"
                print("reuse identity control: passed", flush=True)
                continue
            caught = result.returncode != 0 and any(marker in result.stdout for marker in
                        ["AssertionError", "Deadlock:", "DataFormatException"])
            print(name + "/" + test + (": caught" if caught else ": NOT CAUGHT"), flush=True)
            if not caught: missed.append(name)
    return bool(missed)


if __name__ == "__main__":
    sys.exit(main())
