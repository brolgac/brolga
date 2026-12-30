#!/usr/bin/env python3
"""The linker and libraries that brolgac's archive for Windows carries, so that a user installs
neither.

usage: windows_link.py fetch [TARGET]       download the archives they come from into the cache, once
       windows_link.py write DIR [TARGET]   write the files into the new folder DIR, from the cache
                                            alone

TARGET is x86_64-pc-windows-gnu, as without it, or aarch64-pc-windows-gnullvm.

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

For aarch64-pc-windows-gnullvm rust-lld.exe is from the toolchain for MSVC on aarch64, and one
archive has every lib*.a, libunwind.a among them. It has no libadvapi32.a: the runtime imports
from that library without one. Its libraries are of a newer MinGW-w64 release than those for
x86-64.

A new toolchain needs new pins here. The licences are in crates/brolgac/windows-link. The
MinGW-w64 one is that of release 14.0.0, which the libmingw32.a for aarch64 names. It is the text
of release 12.0.0, which the one for x86-64 names, with one more notice.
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
ARM64 = "aarch64-pc-windows-gnullvm"
# The MinGW-w64 releases of the libraries. The licence text this repository carries covers both.
MINGW_W64 = b"MinGW-W64 Runtime 12.0.0 "
ARM64_MINGW_W64 = b"MinGW-W64 Runtime 14.0.0 "


def component(name, target, sha256):
    file = f"{name}-{RUST}-{target}.tar.xz"
    return Release(name, RUST, f"rust/{file}", f"https://static.rust-lang.org/dist/{file}", sha256,
                   "MIT OR Apache-2.0, and those of what it carries")


LINKER = component("rustc", MSVC, "53cc02e86e43f2c41a73a12f4e585ba17421cb3dab492c88cf92152d0a74ac6e")
LIBRARIES = component("rust-mingw", GNU, "e7c3d3faa0fe5a80b1b8014e9b27ec1a91af83793c10e0320833164939bd989a")
UNWINDER = component("rust-mingw", GNULLVM, "54a03aa8b821b0d0bc4bc826e7e66771483ebaf896fd26d826d67a3bcdfd6006")
ARM64_MSVC = "aarch64-pc-windows-msvc"
ARM64_LINKER = component("rustc", ARM64_MSVC, "247e3323946b3568354bf10d04338805b8db468891d6361c0bc1ede09f5d2de4")
ARM64_LIBRARIES = component("rust-mingw", ARM64, "a3087edd550ce3ba3c0ede99a71ff5423d71966701428158e895272ed5236e4a")
RELEASES = {GNU: (LINKER, LIBRARIES, UNWINDER), ARM64: (ARM64_LINKER, ARM64_LIBRARIES)}

# What the linker is told to read, which `LIBRARIES` in crates/brolgac/src/platform/windows.rs names.
LIBRARY_NAMES = ("mingw32", "mingwex", "msvcrt", "kernel32", "advapi32", "ntdll", "ws2_32", "userenv")
ARM64_LIBRARY_NAMES = ("unwind", "mingw32", "mingwex", "msvcrt", "kernel32", "ntdll", "ws2_32", "userenv")


def fail(message):
    print(f"windows_link: {message}", file=sys.stderr)
    sys.exit(1)


def fetch(target=GNU):
    for release in RELEASES[target]:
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


def write(out, target=GNU):
    """Writes the files for `target` into the new folder `out`."""
    rustc = subprocess.run(["rustc", "--version"], check=True, capture_output=True, text=True, cwd=ROOT).stdout
    if rustc.split()[1] != RUST:
        fail(f"the toolchain is {rustc.strip()}, and the pins are for {RUST}")
    sysroot = pathlib.Path(subprocess.run(["rustc", "--print", "sysroot"], check=True, capture_output=True,
                                          text=True, cwd=ROOT).stdout.strip())
    start = sysroot / "lib/rustlib" / target / "lib/self-contained/crt2.o"
    if not start.is_file():
        fail(f"the target {target} is not installed; run `rustup target add {target}`")
    if target == ARM64:
        files = {
            "crt2.o": start.read_bytes(),
            **members(ARM64_LINKER, ARM64_MSVC, "bin", [LLD]),
            **members(ARM64_LIBRARIES, ARM64, "lib/self-contained",
                      [f"lib{name}.a" for name in ARM64_LIBRARY_NAMES]),
        }
        if ARM64_MINGW_W64 not in files["libmingw32.a"]:
            fail("libmingw32.a is not of the MinGW-w64 release that crates/brolgac/windows-link/"
                 "LICENSE-MINGW-W64 is for")
    else:
        files = {
            "crt2.o": start.read_bytes(),
            **members(LINKER, MSVC, "bin", [LLD]),
            **members(LIBRARIES, GNU, "lib/self-contained", [f"lib{name}.a" for name in LIBRARY_NAMES]),
            **members(UNWINDER, GNULLVM, "lib/self-contained", ["libunwind.a"]),
        }
        if MINGW_W64 not in files["libmingw32.a"]:
            fail("libmingw32.a is not of a MinGW-w64 release that crates/brolgac/windows-link/"
                 "LICENSE-MINGW-W64 covers")
    out.mkdir()
    for name, data in files.items():
        (out / name).write_bytes(data)


def main():
    if sys.argv[1:2] == ["fetch"] and sys.argv[2:] in ([], [GNU], [ARM64]):
        fetch(*sys.argv[2:])
    elif len(sys.argv) in (3, 4) and sys.argv[1] == "write" and sys.argv[3:] in ([], [GNU], [ARM64]):
        write(pathlib.Path(sys.argv[2]), *sys.argv[3:])
    else:
        print(__doc__, file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()
