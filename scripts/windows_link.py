#!/usr/bin/env python3
"""The linker and libraries that brolgac's archive for Windows carries, so that a user installs
neither.

usage: windows_link.py fetch       download the archives they come from into the cache, once
       windows_link.py write DIR   write the files into the new folder DIR, from the cache alone

Everything comes from the Rust project's own archives for the pinned toolchain
(rust-toolchain.toml), at a pinned sha256 each:

  rust-lld.exe       LLD, from the toolchain for MSVC, which dist.py leaves out of the small
                     archive. This LLD needs only libraries that every Windows has. The one
                     for MinGW needs two more of GCC's.
  crt2.o, lib*.a     the MinGW-w64 C runtime and the import libraries of Windows, from the
                     target x86_64-pc-windows-gnu
  libunwind.a        LLVM's, from the target x86_64-pc-windows-gnullvm, in place of GCC's libgcc
                     and libgcc_eh. Those are under the GPL. A program may hold them under GCC's
                     exception, but an archive that held the files themselves would owe their
                     source.

A new toolchain needs new pins here. The licences are in crates/brolgac/windows-link, and the
MinGW-w64 one is of the version that libmingw32.a names.
"""

import hashlib
import pathlib
import subprocess
import sys
import tarfile
import urllib.request

sys.dont_write_bytecode = True
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from upstream import Release  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parent.parent
RUST = "1.101.0"
GNU = "x86_64-pc-windows-gnu"
LLD = "rust-lld.exe"
GNULLVM = "x86_64-pc-windows-gnullvm"
MSVC = "x86_64-pc-windows-msvc"
# The MinGW-w64 release whose licence text this repository carries.
MINGW_W64 = b"MinGW-W64 Runtime 12.0.0 "


def component(name, target, sha256):
    file = f"{name}-{RUST}-{target}.tar.xz"
    return Release(name, RUST, f"rust/{file}", f"https://static.rust-lang.org/dist/{file}", sha256,
                   "MIT OR Apache-2.0, and those of what it carries")


LINKER = component("rustc", MSVC, "53cc02e86e43f2c41a73a12f4e585ba17421cb3dab492c88cf92152d0a74ac6e")
LIBRARIES = component("rust-mingw", GNU, "e7c3d3faa0fe5a80b1b8014e9b27ec1a91af83793c10e0320833164939bd989a")
UNWINDER = component("rust-mingw", GNULLVM, "54a03aa8b821b0d0bc4bc826e7e66771483ebaf896fd26d826d67a3bcdfd6006")
RELEASES = (LINKER, LIBRARIES, UNWINDER)

# What the linker is told to read, which `LIBRARIES` in crates/brolgac/src/platform/windows.rs names.
LIBRARY_NAMES = ("mingw32", "mingwex", "msvcrt", "kernel32", "advapi32", "ntdll", "ws2_32", "userenv")


def fail(message):
    print(f"windows_link: {message}", file=sys.stderr)
    sys.exit(1)


def fetch():
    for release in RELEASES:
        path = release.path()
        path.parent.mkdir(parents=True, exist_ok=True)
        if not release.present():
            with urllib.request.urlopen(release.url) as response:
                data = response.read()
            found = hashlib.sha256(data).hexdigest()
            if found != release.sha256:
                fail(f"{release.url}: sha256 {found}, expected {release.sha256}")
            part = path.with_name(path.name + ".part")
            part.write_bytes(data)
            part.replace(path)
        print(path)


def members(release, target, folder, names):
    """The contents of the files `names` in `folder` of the component for `target`, by name."""
    if not release.present():
        fail(f"{release.path()} is missing; run scripts/windows_link.py fetch")
    try:
        release.bytes()
    except RuntimeError as changed:
        fail(f"{changed}")
    inside = f"/lib/rustlib/{target}/{folder}/"
    found = {}
    with tarfile.open(release.path()) as tar:
        for entry in tar:
            before, _, name = entry.name.rpartition(inside)
            if before and name in names:
                found[name] = tar.extractfile(entry).read()
                if len(found) == len(names):
                    return found
    fail(f"{release.path()} lacks {', '.join(sorted(set(names) - found.keys()))}")


def write(out):
    """Writes the files into the new folder `out`."""
    rustc = subprocess.run(["rustc", "--version"], check=True, capture_output=True, text=True, cwd=ROOT).stdout
    if rustc.split()[1] != RUST:
        fail(f"the toolchain is {rustc.strip()}, and the pins are for {RUST}")
    sysroot = pathlib.Path(subprocess.run(["rustc", "--print", "sysroot"], check=True, capture_output=True,
                                          text=True, cwd=ROOT).stdout.strip())
    start = sysroot / "lib/rustlib" / GNU / "lib/self-contained/crt2.o"
    if not start.is_file():
        fail(f"the target {GNU} is not installed; run `rustup target add {GNU}`")
    files = {
        "crt2.o": start.read_bytes(),
        **members(LINKER, MSVC, "bin", [LLD]),
        **members(LIBRARIES, GNU, "lib/self-contained", [f"lib{name}.a" for name in LIBRARY_NAMES]),
        **members(UNWINDER, GNULLVM, "lib/self-contained", ["libunwind.a"]),
    }
    if MINGW_W64 not in files["libmingw32.a"]:
        fail("libmingw32.a is not of the MinGW-w64 release that crates/brolgac/windows-link/"
             "LICENSE-MINGW-W64 is for")
    out.mkdir()
    for name, data in files.items():
        (out / name).write_bytes(data)


def main():
    if sys.argv[1:] == ["fetch"]:
        fetch()
    elif len(sys.argv) == 3 and sys.argv[1] == "write":
        write(pathlib.Path(sys.argv[2]))
    else:
        print(__doc__, file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()
