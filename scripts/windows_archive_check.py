#!/usr/bin/env python3
"""Checks that brolgac's archive for Windows works on Windows with nothing else installed.

usage: windows_archive_check.py pack PACK          on Linux: PACK, a new folder, gets the class
                                                   files of every program and what the JVM prints
       windows_archive_check.py run ARCHIVE PACK   on Windows, or on WSL 2 from a Windows drive

`run` unpacks ARCHIVE into a folder whose name has a space and a letter outside ASCII. With only
Windows's own folder on PATH it asks for the version and the notices, then checks, builds and runs
each program, and runs it under --run too. Each has to print what the JVM printed. Two builds of
one program have to be the same bytes. Then it tries what differs on Windows: where the output goes,
a project file, a CPU of this machine, and a program that a build for Windows refuses.

An archive without LLD first has to say that it needs one. From then on it finds the LLD of the
other archive, which lies beside it, on PATH.

The programs are the examples and the ones of scripts/dist_check.py, and a fixture that is given
arguments."""
import concurrent.futures, json, os, pathlib, shutil, subprocess, sys, tempfile, time, zipfile

sys.dont_write_bytecode = True
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
ROOT = pathlib.Path(__file__).resolve().parent.parent
FIXTURE_ARGUMENTS = {"ProgramArguments": ["\u00e9 \u00fc", "\u65e5\u672c", "", 'a"b', "c\\"]}
# A fixture that uses sockets.
REFUSED = "SocketLinger"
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
    (out / REFUSED / "classes").mkdir(parents=True)
    subprocess.run(["javac", "-proc:none", "-d", out / REFUSED / "classes", ROOT / f"tests/fixtures/{REFUSED}.java"],
                   check=True)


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

    def users_lld():
        """The other archive's LLD under the name that LLVM gives it, on PATH."""
        folder = work / "llvm"
        folder.mkdir()
        other = archive.with_name(archive.name.replace("-no-lld", ""))
        with zipfile.ZipFile(other) as files:
            (inside,) = (n for n in files.namelist() if n.endswith("/windows-link/rust-lld.exe"))
            (folder / "ld.lld.exe").write_bytes(files.read(inside))
        if os.name == "nt":
            environment["PATH"] += f"{os.pathsep}{folder}"
        else:
            environment.update(PATH=str(folder), WSLENV="PATH/l")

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

    has_lld = (top / "lib" / "brolgac" / "windows-link" / "rust-lld.exe").exists()
    without = "-no-lld" in archive.name
    check(has_lld != without, f"{archive.name} {'has no' if without else 'has a'} rust-lld.exe")
    if without:
        shutil.copytree(packed / "hello", work / "no linker")
        alone = start([brolgac, "--no-project", "-cp", "classes", "--main", "Hello"], work / "no linker")
        check(alone.returncode != 0 and b"Install LLVM" in alone.stderr,
              f"without LLD it says what to install: {alone.stderr.decode(errors='replace').strip()!r}")
        users_lld()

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
    outputs(start, brolgac, packed, work / "outputs")


def outputs(start, brolgac, packed, folder):
    """Where a build writes, and what else differs on Windows."""
    shutil.copytree(packed / "wordcount", folder)
    programs = {p["name"]: p for p in json.loads((packed / "programs.json").read_text())}
    words = programs["wordcount"]
    runs = {bool(case["arguments"]): case["stdout"].encode() for case in words["runs"]}
    what = ["--no-project", "-cp", "classes", "--main", words["main"]]

    def prints(program):
        done = start([folder / program, "sample.txt"], folder)
        return (done.returncode, done.stdout) == (0, runs[True])

    def said(done):
        return f"{done.returncode} {done.stderr.decode(errors='replace').strip()!r}"

    named = start([brolgac, *what], folder)
    check(named.returncode == 0 and prints("a.exe"), f"without -o it writes a.exe: {said(named)}")
    (folder / "old.exe").write_text("not a program")
    over = start([brolgac, *what, "-o", "old.exe"], folder)
    check(over.returncode == 0 and prints("old.exe"), f"it replaces a file: {said(over)}")

    # Reads its standard input until that ends.
    with subprocess.Popen([str(folder / "a.exe")], cwd=folder, stdin=subprocess.PIPE, stdout=subprocess.PIPE) as busy:
        busy.stdin.write((folder / "sample.txt").read_bytes()[:20])
        busy.stdin.flush()
        time.sleep(1)
        check(busy.poll() is None, "a program that waits for input is running")
        running = start([brolgac, *what, "-o", "a.exe"], folder)
        check(running.returncode != 0 and b"a.exe" in running.stderr,
              f"it does not replace a program that is running, and says so: {said(running)}")
        busy.stdin.close()
        busy.wait(LIMIT)
    check(prints("a.exe"), "the program that was running is whole")

    before = {p.name for p in folder.iterdir()}
    check(not any(name.startswith(".brolgac") for name in before), f"no temporary file is left: {sorted(before)}")
    nowhere = start([brolgac, *what, "-o", "NUL"], folder)
    check(nowhere.returncode == 0, f"it writes to NUL: {said(nowhere)}")
    made = {p.name for p in folder.iterdir()} - before
    check(not made, f"which makes no file: {sorted(made)}")

    native = start([brolgac, *what, "--target-cpu=native", "-o", "native.exe"], folder)
    check(native.returncode == 0 and prints("native.exe"), f"--target-cpu=native: {said(native)}")

    (folder / "deep" / "er").mkdir(parents=True)
    shutil.move(folder / "classes", folder / "deep" / "er" / "classes")
    (folder / "brolga.toml").write_text(f"[program]\nmain = \"{words['main']}\"\nclasspath = ['deep\\er\\classes']\n")
    project = start([brolgac, "-o", "project.exe"], folder)
    check(project.returncode == 0 and prints("project.exe"), f"a project file's class path may hold \\: {said(project)}")

    shutil.copytree(packed / REFUSED / "classes", folder / "refused")
    refused = start([brolgac, "--no-project", "-cp", "refused", "--main", REFUSED], folder)
    check(refused.returncode != 0 and b"SocketsUnsupported" in refused.stderr, f"sockets are refused: {said(refused)[:300]}")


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
