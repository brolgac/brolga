#!/usr/bin/env python3
"""Builds a release archive: brolgac-<version>-<target>.tar.gz.

usage: dist.py [--target TRIPLE] [--commit ID] [--out DIR] [--test-licences DIR]

The archive holds one folder, brolgac-<version>-<target>/:

  README.md                   INSTALL.md
  examples/                   the sources and scripts under examples/
  bin/brolgac                 the compiler, built with the `dist` feature
  lib/brolgac/libbrolga_rt.a  the runtime linked into every program
  lib/brolgac/stdlib/         the standard library classes
  lib/brolgac/release         the release id: <version>+<commit>
  lib/brolgac/build-jdk       the version of the javac that built the library
  share/doc/brolgac/          the project's licences, the class library's and runtime's
                              licence files, and THIRD-PARTY (scripts/third_party.py), which
                              includes Rust's library from the toolchain's own records;
                              PROGRAM-NOTICES gathers the notices every built program carries

--target x86_64-pc-windows-gnu builds the archives for Windows, on Linux. They are .zip files. The
compiler is bin/brolgac.exe, and lib/brolgac/windows-link/ holds the linker and the libraries it
links into every program (scripts/windows_link.py, whose `fetch` has to have run). They have no
examples, whose scripts need a Unix shell. The archive whose name ends in -no-lld lacks only
the linker, which is most of the other one's size, and its brolgac takes the user's.

brolgac.exe is linked by the toolchain's LLD. GNU ld drops table entries that the compiler
registers from its crates, so that its brolgac.exe refuses every program, and an older one makes a
program that ends at its start when Windows moves it (platform/windows.rs).

--target aarch64-pc-windows-gnullvm builds the same two archives for Windows on aarch64, on Linux on
aarch64 with llvm-mingw on PATH, whose driver links brolgac.exe with its own LLD.

The compiler and runtime are built in their own target folder, <target dir>/dist, with every
build path remapped (--remap-path-prefix), so neither carries a path of this machine; the build
fails if one, or any path under the home folder, remains. The remap goes through `cargo --config`, which adds to the rustflags in
.cargo/config.toml, where RUSTFLAGS would replace them. The library is built by the development
compiler's --build-stdlib with the javac on PATH, so java.version reports that JDK.

The commit is `git rev-parse HEAD`, with "-dirty" when the tree has changes. A checkout without
.git needs --commit.

The project's licence files, LICENSE-MIT and LICENSE-APACHE, come from the repository root and
the build fails without them. --test-licences DIR takes them from DIR instead, for tests only:
the archive's name then ends in -TEST.

The archive is reproducible: entries sorted, times zero, owner root, modes 0755 or 0644. On macOS
that needs the same Command Line Tools too, since the linker writes the version of their SDK into the
compiler."""
import argparse, gzip, hashlib, io, json, os, pathlib, re, shutil, subprocess, sys, tarfile, zipfile

sys.dont_write_bytecode = True
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import windows_link  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parent.parent
WINDOWS = windows_link.GNU
WINDOWS_ARM64 = windows_link.ARM64
PROJECT_LICENCES = ("LICENSE-MIT", "LICENSE-APACHE")
# The notices every built program carries, in share/doc; `brolgac --notices` prints the file.
PROGRAM_NOTICES = "PROGRAM-NOTICES"
# What an example is made of. Anything else under examples/ was left by running one.
EXAMPLE_SUFFIXES = (".java", ".sh", ".txt")
# The oldest macOS that is supported, which the compiler's file names as every program it builds does.
# Without it rustc writes 11.0.
MACOS = "15.0"
# Licence files of code this repository carries from elsewhere: source, name in share/doc.
CARRIED_LICENCES = (
    ("classlib/LICENSE", "classlib-LICENSE"),
    ("classlib/NOTICE", "classlib-NOTICE"),
    ("crates/brolga-rt/LICENSE-FDLIBM", "runtime-LICENSE-FDLIBM"),
    ("crates/brolga-rt/LICENSE-UNICODE", "runtime-LICENSE-UNICODE"),
    ("crates/brolga-rt/LICENSE-CORE-MATH", "runtime-LICENSE-CORE-MATH"),
    ("jstdlib/NOTICE", "stdlib-NOTICE"),
    ("jstdlib/LICENSE-UNICODE", "stdlib-LICENSE-UNICODE"),
)
# Those of what an archive for Windows also carries, which is in every program for Windows too.
WINDOWS_LICENCES = (
    ("crates/brolgac/windows-link/LICENSE-MINGW-W64", "windows-LICENSE-MINGW-W64"),
    ("crates/brolgac/windows-link/LICENSE-LLVM", "windows-LICENSE-LLVM"),
)


def fail(message):
    print(f"dist: {message}", file=sys.stderr)
    sys.exit(1)


def run(cmd, **kw):
    return subprocess.run(cmd, check=True, cwd=ROOT, **kw)


def output(cmd, **kw):
    return run(cmd, capture_output=True, text=True, **kw).stdout


def commit_id(given):
    if given:
        return given
    if not (ROOT / ".git").exists():
        fail("this checkout has no .git, so pass --commit with the commit being released")
    head = output(["git", "rev-parse", "HEAD"]).strip()
    dirty = output(["git", "status", "--porcelain"]).strip()
    return head + ("-dirty" if dirty else "")


def javac_version():
    """The version on the `javac ` line of `javac -version`, as the library build reads it."""
    text = subprocess.run(["javac", "-version"], check=True, capture_output=True, text=True).stdout
    for line in text.splitlines():
        if line.startswith("javac "):
            return line[len("javac "):].strip()
    fail(f"no version line in `javac -version` output: {text!r}")


def licence_files(test_dir):
    folder = pathlib.Path(test_dir).resolve() if test_dir else ROOT
    missing = [n for n in PROJECT_LICENCES if not (folder / n).is_file()]
    if missing:
        fail(f"{folder} has no {' or '.join(missing)}. The project's licence files and their "
             f"copyright line are the owner's to add; a release cannot be built without them")
    return [(folder / n, n) for n in PROJECT_LICENCES]


# dlltool names the symbols of an import library after the path it writes the library to, and rustc
# has it write to a folder of the build with a random name. This one stands before it on PATH. It
# gives dlltool a path without either, which still names the crate, since two crates may import from
# one DLL.
DLLTOOL = """#!{python} -I
import os, pathlib, re, shutil, subprocess, sys, tempfile
arguments = sys.argv[1:]
at = arguments.index("-l") + 1
library = pathlib.Path(arguments[at])
parts = library.relative_to({build!r}).parts
arguments[at] = "-".join(p for p in parts if not re.fullmatch("rustc[A-Za-z0-9]{{6}}", p))
with tempfile.TemporaryDirectory() as folder:
    done = subprocess.run([{dlltool!r}, *arguments], cwd=folder)
    if done.returncode == 0:
        shutil.move(os.path.join(folder, arguments[at]), library)
sys.exit(done.returncode)
"""


def path_with_dlltool(dist_target, target):
    """PATH with DLLTOOL's folder first."""
    name = "aarch64-w64-mingw32-dlltool" if target == WINDOWS_ARM64 else "x86_64-w64-mingw32-dlltool"
    dlltool = shutil.which(name)
    if dlltool is None:
        fail(f"{name} is not on PATH; it comes with {'llvm-mingw' if target == WINDOWS_ARM64 else 'MinGW-w64'}")
    folder = dist_target / "dlltool"
    folder.mkdir(parents=True, exist_ok=True)
    (folder / name).write_text(DLLTOOL.format(python=sys.executable, build=str(dist_target), dlltool=dlltool))
    (folder / name).chmod(0o755)
    return f"{folder}{os.pathsep}{os.environ['PATH']}"


# GCC's driver links through collect2, which finds the linker. Debian and Ubuntu build MinGW-w64's
# collect2 with a fixed linker, and it runs that one whatever -fuse-ld says. This one stands in for
# it in a folder that the driver is told to search first.
COLLECT2 = """#!{python} -I
import os, sys
os.execv({lld!r}, [{lld!r}, *(a for a in sys.argv[1:] if not a.startswith("-fuse-ld="))])
"""


def lld_arguments(dist_target, host):
    """What makes MinGW-w64's GCC driver link with the toolchain's LLD."""
    lld = pathlib.Path(output(["rustc", "--print", "sysroot"]).strip()) / f"lib/rustlib/{host}/bin/gcc-ld/ld.lld"
    folder = dist_target / "collect2"
    folder.mkdir(parents=True, exist_ok=True)
    (folder / "collect2").write_text(COLLECT2.format(python=sys.executable, lld=str(lld)))
    (folder / "collect2").chmod(0o755)
    asked = [f"-B{folder}", "-fuse-ld=lld"]
    driver = shutil.which("x86_64-w64-mingw32-gcc")
    if driver is None:
        fail("x86_64-w64-mingw32-gcc is not on PATH; it comes with MinGW-w64")
    ours = output([lld, "--version"])
    found = subprocess.run([driver, *asked, "-Wl,--version"], capture_output=True, text=True)
    if found.returncode != 0 or found.stdout != ours:
        fail(f"{driver} does not link with {lld} but answers: {found.stdout}{found.stderr}")
    return asked


# llvm-mingw's libunwind names its own sources where llvm-mingw was built, which is a home folder
# that a GitHub runner has too. It is in the brolgac.exe for Windows on aarch64, which llvm-mingw
# links, and in nothing else.
LLVM_MINGW_PATH = b"/home/runner/work/llvm-mingw/llvm-mingw/"


def host_paths(remaps, files, others=None):
    """Each (file, path) where a build path still appears in a built file, as it is or as dlltool
    writes it in a symbol's name. `others` gives, for a file, a path in it that is not one of this
    build."""
    found = []
    for f in files:
        data = f.read_bytes()
        if others and f in others:
            data = data.replace(others[f], b"")
        for path in remaps:
            if path.encode() in data or re.sub("[^A-Za-z0-9]", "_", path).encode() in data:
                found.append((f, path))
    return found


def add_tree(tar, folder, arcroot):
    entries = sorted(folder.rglob("*"))
    for path in [folder] + entries:
        rel = path.relative_to(folder)
        info = tarfile.TarInfo(str(pathlib.PurePosixPath(arcroot) / rel) if rel.parts else arcroot)
        info.mtime = 0
        info.uid = info.gid = 0
        info.uname = info.gname = "root"
        if path.is_dir():
            info.type = tarfile.DIRTYPE
            info.mode = 0o755
            tar.addfile(info)
        else:
            info.size = path.stat().st_size
            info.mode = 0o755 if os.access(path, os.X_OK) else 0o644
            with path.open("rb") as f:
                tar.addfile(info, f)


def zip_tree(folder, archive):
    """Writes `folder` and what is in it to `archive`, sorted and with one time for every file."""
    with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as out:
        for path in sorted(p for p in folder.rglob("*") if p.is_file()):
            info = zipfile.ZipInfo(path.relative_to(folder.parent).as_posix())
            info.compress_type = zipfile.ZIP_DEFLATED
            info.create_system = 0
            out.writestr(info, path.read_bytes())


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("--target", choices=[WINDOWS, WINDOWS_ARM64], help="build for this system (default: this machine's)")
    ap.add_argument("--commit", help="the commit being released, for a checkout without .git")
    ap.add_argument("--out", help="folder for the archive (default <target dir>/dist)")
    ap.add_argument("--test-licences", metavar="DIR",
                    help="tests only: take LICENSE-MIT and LICENSE-APACHE from DIR; the archive is named -TEST")
    args = ap.parse_args()

    licences = licence_files(args.test_licences)
    commit = commit_id(args.commit)
    rustc = dict(l.split(": ", 1) for l in output(["rustc", "-vV"]).splitlines() if ": " in l)
    host = rustc["host"]
    target = args.target or host
    windows = target in (WINDOWS, WINDOWS_ARM64)
    meta = json.loads(output(["cargo", "metadata", "--format-version", "1", "--no-deps", "--locked"]))
    version = next(p["version"] for p in meta["packages"] if p["name"] == "brolgac")
    target_dir = pathlib.Path(meta["target_directory"]).resolve()
    dist_target = target_dir / "dist"
    out = pathlib.Path(args.out).resolve() if args.out else dist_target
    cargo_home = pathlib.Path(os.environ.get("CARGO_HOME", pathlib.Path.home() / ".cargo")).resolve()

    # With the rust-src component installed, rustc names the standard library's files by their place
    # on this machine. The name it gets here is the one rustc uses without the component.
    std = pathlib.Path(output(["rustc", "--print", "sysroot"]).strip()) / "lib/rustlib/src/rust"

    # Longer prefixes last: when several match, rustc applies the last.
    remaps = sorted({str(ROOT): "/brolgac", str(cargo_home): "/cargo", str(dist_target): "/build",
                     str(std): f"/rustc/{rustc['commit-hash']}"}.items(), key=lambda kv: len(kv[0]))
    flags = [f"--remap-path-prefix={path}={to}" for path, to in remaps]
    if target == WINDOWS:
        flags += [f"-Clink-arg={a}" for a in lld_arguments(dist_target, host)]
    if windows:
        flags += ["-Clink-arg=-Wl,--no-insert-timestamp"]
    config = f"target.{target}.rustflags={json.dumps(flags)}"

    print(f"dist: brolgac {version}+{commit} for {target}", file=sys.stderr)
    for package in (["--profile", "dist", "-p", "brolgac", "--features", "brolgac/dist"],
                    ["--release", "-p", "brolga-rt"]):
        run(["cargo", "build", *package, "--locked", "-q", "--config", config,
             *(["--target", target] if windows else [])],
            env={**os.environ, "BROLGAC_COMMIT": commit, "CARGO_TARGET_DIR": str(dist_target),
                 **({"PATH": path_with_dlltool(dist_target, target)} if windows else {}),
                 **({"MACOSX_DEPLOYMENT_TARGET": MACOS} if host.endswith("-apple-darwin") else {})})
    # The development compiler builds the library. Built second and with the same packages as
    # `just verify`'s release part, so beside that part it waits for cargo's lock and then has
    # nothing left to do.
    run(["cargo", "build", "--release", "--locked", "-q", "-p", "brolgac", "-p", "brolga-rt"])
    built = dist_target / target if windows else dist_target
    compiler = built / "dist" / ("brolgac.exe" if windows else "brolgac")
    runtime = built / "release" / "libbrolga_rt.a"
    # The home folder catches what the remaps do not cover, such as a rustup toolchain.
    leaks = host_paths([p for p, _ in remaps] + [str(pathlib.Path.home())], [compiler, runtime],
                       {compiler: LLVM_MINGW_PATH} if target == WINDOWS_ARM64 else None)
    if leaks:
        fail("build paths left in the release: " + ", ".join(f"{p} in {f.name}" for f, p in leaks))

    name = f"brolgac-{version}-{target}"
    stage = dist_target / "stage"
    if stage.exists():
        shutil.rmtree(stage)
    top = stage / name
    lib = top / "lib" / "brolgac"
    doc = top / "share" / "doc" / "brolgac"
    for d in (top / "bin", lib, doc):
        d.mkdir(parents=True)
    shutil.copy(compiler, top / "bin" / compiler.name)
    shutil.copy(runtime, lib / "libbrolga_rt.a")
    if windows:
        windows_link.write(lib / "windows-link", target)
    carried = CARRIED_LICENCES + (WINDOWS_LICENCES if windows else ())
    run([str(target_dir / "release" / "brolgac"), "--build-stdlib", str(lib / "stdlib")],
        stdout=subprocess.DEVNULL)
    (lib / "release").write_text(f"{version}+{commit}\n")
    (lib / "build-jdk").write_text(javac_version() + "\n")
    for src, dst in licences + [(ROOT / s, d) for s, d in carried]:
        shutil.copy(src, doc / dst)
    shutil.copy(ROOT / ("docs/windows.md" if windows else "INSTALL.md"), top / "README.md")
    for src in [] if windows else sorted((ROOT / "examples").rglob("*")):
        if src.is_file() and src.suffix in EXAMPLE_SUFFIXES:
            dst = top / src.relative_to(ROOT)
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy(src, dst)
    included = [f"{d}={doc / d}" for d in PROJECT_LICENCES + tuple(d for _, d in carried)]
    run([sys.executable, str(ROOT / "scripts" / "third_party.py"), "--target", target,
         "--runtime", str(runtime), "--out", str(doc / "THIRD-PARTY"),
         "--programs-out", str(doc / PROGRAM_NOTICES)]
        + [arg for item in included for arg in ("--include", item)], stdout=subprocess.DEVNULL)

    out.mkdir(parents=True, exist_ok=True)
    test = "-TEST" if args.test_licences else ""
    archives = [out / f"{name}{test}{'.zip' if windows else '.tar.gz'}"]
    if windows:
        zip_tree(top, archives[0])
        (lib / "windows-link" / windows_link.LLD).unlink()
        archives.append(out / f"{name}-no-lld{test}.zip")
        zip_tree(top, archives[1])
    else:
        buf = io.BytesIO()
        with tarfile.open(fileobj=buf, mode="w", format=tarfile.PAX_FORMAT) as tar:
            add_tree(tar, top, name)
        with open(archives[0], "wb") as f, gzip.GzipFile(filename="", mode="wb", fileobj=f, mtime=0) as gz:
            gz.write(buf.getvalue())
    shutil.rmtree(stage)
    for archive in archives:
        print(f"{archive}\nsha256 {hashlib.sha256(archive.read_bytes()).hexdigest()}")


if __name__ == "__main__":
    main()
