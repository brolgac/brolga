# Fixture sweep on Windows x64 with MinGW

`sweep.py` builds each top-level fixture of `tests/fixtures/` for Windows and compares its
standard output and exit status with the JVM's. It is not the differential test suite: it runs
one optimized build with no arguments or input, and the JVM it compares with is the Linux one.

## Result

2026-12-23, branch `windows-default-locale`, Windows 11 build 26300 under WSL 2 interop,
JDK 25.0.5, GCC 13 and GNU ld 2.41.90 from Ubuntu 24.04's `mingw-w64`.

| Outcome | Fixtures |
| --- | --- |
| Same output and status as the JVM | 496 |
| Different | 23 |
| Left out: the Linux build does not match the JVM when run this way | 49 |

Fixtures whose names say they probe a limit of the system are not run (`PROBES_A_LIMIT`).

| Cause of a difference | Fixtures | Note |
| --- | --- | --- |
| Default locale | about 9 | Windows gives `en_US` where this Linux gives `en`; the host differs, not the build. It comes from the library's fallback and not yet from the system's setting |
| Host facts | 5 | `os.name`, `user.home`, the temporary folder's name and the order of a folder's entries, which differ rightly |
| The fixture reads `/proc` itself | 4 | `/proc/self/fd` to count open files, which the tests switch off on macOS, and `/proc/self/mountinfo` |
| Making a symbolic link is refused | 3 | Windows lets an ordinary process make one only in developer mode, which was off |
| Not examined | 2 | `FilesWalkTree`, `PrintFileConstructors` |

No fixture crashes, and none differs in what it computes.

## After upstream's 0.2

2026-12-25, with upstream's `main` at its 0.2 release merged in (835 fixtures), same machine.

| Outcome | Fixtures |
| --- | --- |
| Same output and status as the JVM | 699 |
| Different | 29 |
| Left out: uses sockets, which a build for Windows refuses | 17 |
| Left out: the Linux build does not match the JVM when run this way | 76 |

The counts are from the run before `StackWalking` was fixed, with that fixture moved to the
first row after it was rerun alone. The new differences are file times (Windows keeps units of
100 ns, and keeps a time before 1970), three more fixtures that make symbolic links, and one
that takes `/x` for a folder that does not exist, where this machine has a drive `X:`.

## Path errors

The Windows runner may make symbolic links, so five fixtures run further there than from
WSL 2. `sweep.py run` keeps what each differing fixture printed in `PACK/differences`, and the
workflow uploads it. Read in full, the differences were not about links. Six were faults of
the POSIX layer, corrected on 2026-12-26:

| Call | Was | Is, as on Linux |
| --- | --- | --- |
| Any call on `file/a`, where `file` is a file | "No such file" | "Not a directory" |
| Any call on a name longer than 255 | "No such file" | "File name too long" |
| Any call on a path of 248 units or more | "No such file" | works: such a path goes to Windows whole, after `\\?\` |
| Opening a folder for writing | "Permission denied", or "File exists" when elevated | "Is a directory" |
| Making a new file where a dangling link is | made the link's target | "File exists" |
| Removing the folder `d/.` | removed `d` | "Invalid argument" |

The cases without links were compared with the JVM from WSL 2 and agree. The
case with a link runs only on the runner.

What still differs in those fixtures is Windows itself: a name is found whatever its case
(`RealNames548`), a file has one read-only flag and no permission bits (`FilesCopyStream`,
`FileAttributes548`), and a file time has units of 100 ns.

## The linker and the load address

Whether Windows may load a program at an address it picks for each run (address space layout
randomization) depends on the linker that `x86_64-w64-mingw32-gcc` runs:

| Linker | The program loads |
| --- | --- |
| GNU ld 2.44 or newer | at an address Windows picks |
| LLD | at an address Windows picks |
| GNU ld before 2.44, or one `brolgac` does not recognize | where it was linked for |

Rust 1.101 gives the runtime thread-local variables that the linker places, and Rust asks for
GNU ld 2.44 or newer for that. An older GNU ld writes an executable that fails at its first
thread-local variable when Windows loads it anywhere but where it was linked for. So before
each link `brolgac` asks the linker for its version with `-Wl,--version`, and for an older one
links with `--disable-dynamicbase` and without relocations. The program then runs the same, at
one address. The version is read as printed, so a distribution's 2.43 that carries the
correction still counts as older.

To get a randomized address, install a newer linker: Debian 13 has GNU ld 2.44 in
`binutils-mingw-w64-x86-64`, and Ubuntu 24.04 and 25.04 have older ones. Ubuntu 24.04's
`x86_64-w64-mingw32-gcc` runs the linker at `/usr/bin/x86_64-w64-mingw32-ld` whatever `PATH`
holds, so the newer linker has to be the file at that path. Nothing is printed
about which case a build took. `sweep.py layout PACK fixed|random` reads it from a program's
header.

The workflow checks both cases. Its fixtures are linked by Ubuntu 24.04's GNU ld 2.41.90 and
must load at one address. The fixtures with `Thread` in their names are then linked again by
GNU ld 2.44, taken from Debian's package at a pinned checksum and put in the place of the
runner's linker, must load at any address, and run on Windows like the rest.

## Symbolic links

Reading and following a link works for any process. `Files.createSymbolicLink` fails with
"Operation not permitted" unless the process is elevated or developer mode is on. A junction
or a cloud placeholder is not a symbolic link: it reads as the folder or file it stands for.
Checked by hand on a link Windows ships (`C:\Users\All Users`, which reads as `/c/ProgramData`);
no link was made in any run, so making one is untested.

## Paths

A program sees one tree, as on Linux. A drive is a folder at the root named by its letter, and a
network share lies under `/unc`: `/c/Users/me` is `C:\Users\me`, and `/unc/host/share/file` is
`\\host\share\file`. `user.dir`, `user.home`, `java.io.tmpdir` and canonical paths have that
form. The POSIX layer converts in both directions (`windows_path` and `posix_path` in
`crates/brolga-winposix/src/paths.rs`), and the Java library is unchanged.

A path in Windows's own form opens the right file, but the library's path classes take it for
a relative name, so `Path.of("C:\\x").isAbsolute()` is false and `toAbsolutePath` puts the
current folder in front of it. A program on a Windows JVM prints `C:\Users\me` where one
built here prints `/c/Users/me`.

## Windows on aarch64

2026-12-28, Windows 11 build 26300 on aarch64 under WSL 2, JDK 25.0.5.1, llvm-mingw 20261215
(LLD 23.1.8), built with `--target=aarch64-pc-windows-gnullvm`:

| Result | Fixtures |
| --- | ---: |
| Same as the JVM | 1011 |
| Different | 34 |
| Left out (the JVM or the Linux program was not usable as an oracle) | 251 |

No program crashed and none computed a wrong value. 24 of the 34 are on
`known-differences.txt`, which was written for x86-64. Of the other ten:

- `AttributeTypes`: the order of a folder's entries.
- `FileMoveChecks`, `FilesCopyStream`, `Rewrite464Callbacks`: Windows refused a symbolic link,
  because this machine has developer mode off and the run was not elevated.
- `ForeignVariableNumbers`: the default lookup finds no `snprintf`, because `msvcrt.dll` on
  aarch64 does not export it.
- `FileAttributes548`, `FileStreamDevices`, `FilesWalkGone`, `RealNames548`,
  `SecureDirectoryCrossDevice466`: not examined.

On 2026-12-29, after Windows on x86-64 got its own way to pass structs and variable arguments
to C, the same run gave 1016 the same, 35 different and 254 left out, and every one of the 35 is
on `known-differences.txt`.

The 1011 were then run again with `JRT_GC_STRESS=1`, which collects at every allocation, and
compared with their own plain runs: 990 printed the same, 18 did not finish in 180 seconds, and
three differed. The three are expected to: `CoderBlocks` and `CoderStreams` take fewer cases
when the variable is set, and `ReferenceRemoveIdle` prints whether a referent was collected.

## Running it

`sweep.py OUT_DIR [NAME_FILTER]` builds and runs under WSL 2, after
`cargo build --release -p brolgac -p brolga-rt` and the same for `brolga-rt` with
`--target x86_64-pc-windows-gnu`, or with `--target aarch64-pc-windows-gnullvm` on an aarch64
machine.

Every run gets 256 MB of heap and four fixtures run at a time. Do not raise either without
thought: a fixture that allocates until refused otherwise takes the machine's memory on the
JVM and as a Linux program at once, which has run the WSL 2 machine out of memory.

## On a Windows machine

`sweep.py build PACK` makes the programs on Linux and writes what the JVM printed, and
`sweep.py run PACK known-differences.txt` runs them on Windows. The run fails when the fixtures
that differ are not exactly the ones `known-differences.txt` lists, so a new difference and
one that has gone both show. A name the list marks with `?` may differ or not. The workflow
`.github/workflows/windows.yml` does the two steps on a Linux and a Windows runner.

The result table above comes from a run under WSL 2 that started in a folder of the WSL file
system. There a path such as `/dev/urandom` or `/etc/mime.types` reaches WSL's own file, which
no Windows machine has. On a hosted Windows runner (2026-12-24, `windows-2025`) 493 of 519
fixtures matched: three more differed, each a fixture written for a Linux host, and the runner,
which is elevated, could make symbolic links. To see the same from WSL, put the pack on a
Windows drive and set `TMPDIR` to a folder there before `sweep.py run`.
