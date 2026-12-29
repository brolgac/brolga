#!/usr/bin/env python3
"""Checks that brolgac's archive for Windows works on Windows with nothing else installed.

usage: windows_archive_check.py pack PACK          on Linux: PACK, a new folder, gets the class
                                                   files of every program and what the JVM prints
       windows_archive_check.py run ARCHIVE PACK   on Windows, or on WSL 2 from a Windows drive

`run` unpacks ARCHIVE into a folder whose name has a space and a letter outside ASCII. With only
Windows's own folder on PATH it asks for the version and the notices, then checks, builds and runs
each program, and runs it under --run too. Each has to print what the JVM printed. Two builds of
one program have to be the same bytes.

The programs are the examples and the ones of scripts/dist_check.py, and a fixture that is given
arguments."""
import concurrent.futures, json, os, pathlib, shutil, subprocess, sys, tempfile, zipfile

sys.dont_write_bytecode = True
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
ROOT = pathlib.Path(__file__).resolve().parent.parent
FIXTURE_ARGUMENTS = {"ProgramArguments": ["\u00e9 \u00fc", "\u65e5\u672c", "", 'a"b', "c\\"]}
LIMIT = 120
WORKERS = 4
failures = []


def check(ok, what):
    print(("PASS " if ok else "FAIL ") + what.encode("ascii", "backslashreplace").decode(), flush=True)
    if not ok:
        failures.append(what)


def pack(out):
    import dist_check

    out.mkdir(parents=True)
    programs = []

    def add(name, main, class_path, sources, runs):
        folder = out / name
        (folder / "classes").mkdir(parents=True)
        subprocess.run(["javac", "-proc:none", "-d", folder / "classes", *sources], check=True)
        if "money.jar" in class_path:
            # The example's own script puts these classes into a jar.
            subprocess.run(["jar", "--create", "--file", folder / "money.jar", "--date", "2020-01-01T00:00:00Z",
                            "-C", folder / "classes", "money"], check=True)
            shutil.rmtree(folder / "classes" / "money")
        entry = {"name": name, "main": main, "class_path": class_path.split(":"), "runs": []}
        for arguments, stdin in runs:
            for file in {*arguments, stdin} - {None}:
                if (ROOT / "examples" / name / file).is_file() and file:
                    shutil.copy(ROOT / "examples" / name / file, folder / file)
            text = (folder / stdin).read_bytes() if stdin else b""
            done = subprocess.run(["java", "-cp", class_path, main, *arguments], cwd=folder, input=text,
                                  capture_output=True, check=True)
            entry["runs"].append({"arguments": arguments, "stdin": stdin, "stdout": done.stdout.decode()})
        programs.append(entry)

    for name, (class_path, main, runs) in dist_check.EXAMPLES.items():
        add(name, main, class_path, sorted((ROOT / "examples" / name).rglob("*.java")), runs)
    for source in [*dist_check.PROGRAMS, "tests/fixtures/ProgramArguments.java"]:
        main = pathlib.Path(source).stem
        add(f"program-{main}", main, "classes", [ROOT / source], [(FIXTURE_ARGUMENTS.get(main, []), None)])
    (out / "programs.json").write_text(json.dumps(programs, indent=1))


def clean_environment():
    """What a program needs of the environment on Windows, with nothing of a developer's in it."""
    if os.name != "nt":
        # WSL passes no variable on, and Windows gives its own PATH.
        return dict(os.environ, WSLENV="")
    root = os.environ["SystemRoot"]
    kept = {name: os.environ[name] for name in ("SystemRoot", "TEMP", "TMP", "USERPROFILE") if name in os.environ}
    return {**kept, "PATH": f"{root}\\System32"}


def run(archive, packed, work):
    environment = clean_environment()

    def start(command, cwd, stdin=b""):
        return subprocess.run([str(part) for part in command], cwd=cwd, env=environment, input=stdin,
                              capture_output=True, timeout=LIMIT)

    with zipfile.ZipFile(archive) as files:
        files.extractall(work / "a folder \u00e9")
    (top,) = (work / "a folder \u00e9").iterdir()
    brolgac = top / "bin" / "brolgac.exe"
    version = start([brolgac, "--version"], work)
    check(version.returncode == 0 and b"index matches this compiler" in version.stdout,
          f"--version: {version.stdout.decode(errors='replace').strip()!r}")
    notices = start([brolgac, "--notices"], work).stdout
    check(b"MinGW-w64" in notices and b"LLVM" in notices, "--notices names what every program links")

    def one(program):
        name = program["name"]
        folder = work / name
        shutil.copytree(packed / name, folder)
        what = ["--no-project", "-cp", ";".join(program["class_path"]), "--main", program["main"]]
        checked = start([brolgac, *what, "--check"], folder)
        check(checked.returncode == 0, f"{name}: --check finds nothing {checked.stderr.decode(errors='replace')}")
        built = [start([brolgac, *what, "-o", f"{n}.exe"], folder) for n in ("one", "two")]
        if any(b.returncode != 0 for b in built):
            check(False, f"{name}: it builds: {built[0].stderr.decode(errors='replace')}")
            return
        check((folder / "one.exe").read_bytes() == (folder / "two.exe").read_bytes(),
              f"{name}: two builds are the same bytes")
        for case in program["runs"]:
            stdin = (folder / case["stdin"]).read_bytes() if case["stdin"] else b""
            for how, command in (("built", [folder / "one.exe"]), ("--run", [brolgac, *what, "--run", "--"])):
                done = start([*command, *case["arguments"]], folder, stdin)
                check((done.returncode, done.stdout) == (0, case["stdout"].encode()),
                      f"{name} {case['arguments']}, {how}: prints what the JVM prints")

    with concurrent.futures.ThreadPoolExecutor(WORKERS) as pool:
        list(pool.map(one, json.loads((packed / "programs.json").read_text())))


def main():
    if len(sys.argv) == 3 and sys.argv[1] == "pack":
        return pack(pathlib.Path(sys.argv[2]).resolve())
    if len(sys.argv) != 4 or sys.argv[1] != "run":
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    archive, packed = (pathlib.Path(p).resolve() for p in sys.argv[2:])
    with tempfile.TemporaryDirectory(prefix="brolgac-archive-", dir=os.environ.get("RUNNER_TEMP")) as work:
        run(archive, packed, pathlib.Path(work).resolve())
    print("RESULT: " + ("PASS" if not failures else f"FAIL ({len(failures)})"))
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
