# 0112: A built program's notices are one file, printed by `brolgac --notices`

- Status: adopted
- Date: 2026-12-12

## Decision

A release archive carries `share/doc/brolgac/PROGRAM-NOTICES`: the licence notices that go with any program the compiler builds. `brolgac --notices` prints that file byte for byte. `INSTALL.md` tells whoever distributes a built program to pass it on. A development build has no such file and says so.

The file covers what the compiler adds to a program: the runtime, the crates the runtime links (`libc`, `libm`), Rust's library for the pinned toolchain, the library classes with TeaVM's and ThreeTen-Backport's notices, the fdlibm port's Sun notice, the Unicode and CLDR data terms, a notice for the CORE-MATH cube root, and the project's own two licences. Nothing that is only in the compiler is in it; Cranelift is not linked into programs.

`THIRD-PARTY`, which lists every crate in the compiler and the runtime, marks as "in every program" only what a program links.

Five licence calls the owner confirmed on 2026-12-12 are recorded here:

1. The copyright line stays "Copyright (c) 2026 the brolgac authors".
2. A built program's notices are handled as above.
3. The runtime and library carry no runtime exception. A program that ships must carry the third-party notices anyway, and the project's own is one more entry in the same file. Rust's library has none either.
4. The 28 rows that decision 0074 kept from the JDK (`scripts/data/jdk_departures.toml`), the `getZoneStrings` row order and the 13 `SystemV` lines are accepted: each is a fact read through the public API.
5. `java.time` from ThreeTen-Backport through TeaVM (decision 0051) is confirmed.

Contributions come in under `MIT OR Apache-2.0` with no signed agreement (`CONTRIBUTING.md`), agreed the same day.

## Context

Issue 22. The runtime and the library classes are linked into every binary, so someone who ships a built program redistributes Apache-2.0, BSD-3-Clause and MIT code. An archive shipped `THIRD-PARTY` and the licence texts, but nothing told a user to pass notices on, the compiler could not print them, and `THIRD-PARTY` marked six build-script crates as linked into programs.

## Evidence

- `scripts/dist_check.py` takes its expectations from the tree, not from the generator's lists: the licence files under `classlib/`, `jstdlib/` and `crates/brolga-rt/`, and the crate set from `cargo tree -e normal`. Five planted faults each fail it: the cube root notice dropped, `classlib/NOTICE` dropped, `libm` left out, build dependencies counted as linked, every crate marked.
- A program that calls every `Math` and `StrictMath` function has no Cranelift symbol.
- `--notices` was compared byte for byte from a moved installation; with the file gone it exits 1 and names the path.

## Licence

**The CORE-MATH cube root.** `libm` 0.2.16's `src/math/cbrt.rs` is a port of CORE-MATH's `cbrt.c`, MIT, "Copyright (c) 2021-2022 Alexei Sibidanov". `libm`'s own `LICENSE.txt` does not name that author, so a notice built from crate licence files alone leaves him out, and `main`'s `THIRD-PARTY` did. `Math.cbrt` links that code. `crates/brolga-rt/LICENSE-CORE-MATH` gives the notice, with the MIT text from `libm` and the copyright line from the source file. This was the reviewer's call, and the owner confirmed it on 2026-12-13: MIT asks for the copyright notice to travel with copies, and giving one costs nothing.

`third_party.py` now fails when a source file of a linked crate names a copyright holder the notices do not. It reads lines of the form `Copyright <year> <holder>` only.

**Who the contributor is.** Confirmed by the owner on 2026-12-13, after four pull requests by an outside contributor's agent merged that day, each stating which AI model wrote it. The contributor is the holder of the account that opens the pull request, whatever tool wrote the change. That person offers it under `MIT OR Apache-2.0` and answers for it. `CONTRIBUTING.md` says so. The project's own commits by its bot account stand on the same footing, with the owner as the person.

## What is given up

- **Completeness is checked narrowly.** The holder check sees one line format. It checks that a name appears, not that a licence's conditions do: `libm`'s `exp2.rs` is BSD-2-Clause and its conditions are not in the notices; `exp2` is not linked today.
- **Rust's library section lists more than is linked**, because the toolchain's record does not say which version of a crate was used. Whether `compiler_builtins` has per-file authors that record leaves out was not checked.
- **The C start-up files** (`crt1.o`, `crti.o`, `crtn.o`, gcc's `crtbegin.o`) are not listed. glibc's and gcc's terms permit linking without a notice, read from upstream and a distribution's copyright file, not from every installed version. A toolchain that links its C library statically would need that library's notice.
- `--notices` does not check that the documentation folder belongs to the same release as the binary.
- No legal reading of Cranelift's LLVM exception was made. The fact relied on is that no Cranelift code is in a built program.

## What would reopen it

- A new linked crate, or a `libm` upgrade whose files name a holder in a form the check does not read.
- Static linking of the C library, or a target other than glibc on Linux.
- Legal advice before 1.0 that the notices are incomplete or that a runtime exception is wanted.
