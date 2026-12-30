# 0269: Windows on ARM64 is a target of its own, linked with LLVM's tools

- Status: adopted
- Date: 2026-12-29
- Issue: #486

## Decision

`brolgac` builds programs for Windows on ARM64. The target is `aarch64-pc-windows-gnullvm`, which is Rust's name for it.

- A compiler builds for the kind of processor it runs on. So a Linux machine with an ARM64 processor builds for Windows on ARM64, and one with an x86-64 processor for Windows on x86-64.
- On Linux the program is linked with llvm-mingw. On Windows `brolgac` links with the LLD and the libraries of its own archive, as on x86-64.
- Both Windows archives carry one text of MinGW-w64's licence, that of version 14.0.0. It is the text of 12.0.0, whose libraries the x86-64 archive has, with one notice more.
- The packaging script checks that no path of the build machine is in `brolgac.exe`. For this target it passes over one path that llvm-mingw's own library carries, `/home/runner/work/llvm-mingw/llvm-mingw/`.
- The licence check passes over archive members named like `kernel32.dll` for this target. LLVM gives that name to a member that only lists the functions imported from a library of Windows.

## Context

MinGW-w64's gcc, which links for Windows on x86-64, has no package for Windows on ARM64 in Debian or Ubuntu. Rust has two targets for Windows on ARM64: one for Microsoft's linker, and this one for LLVM's tools. This one needs nothing from Microsoft on the machine that builds.

The library that writes object files for the compiler can't write two of the relocations that ARM64 code needs in a Windows object. The compiler adds them to the finished file itself (`codegen/object_module.rs`).

## Evidence

On GitHub's Windows machine with an ARM64 processor, 1,019 test programs print what a JVM prints. 37 print something else, the same 37 as on Windows on x86-64, each with its reason in `experiments/windows-sweep/known-differences.txt` (#1128, run on the contributor's fork on 2026-12-29).

## What is given up

- An x86-64 machine doesn't build for Windows on ARM64, nor the other way round.
- The extra notice in the x86-64 archive belongs to code that archive may not contain.
- C can't call back into a Java program there yet, as on Linux on ARM64 (#1136).

## What would reopen it

- The code generator can write programs for another processor than its own.
- A distribution packages a gcc for Windows on ARM64.
- The object file library writes the two relocations. The compiler's own step then goes.
