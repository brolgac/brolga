# Building a Windows program

Experimental. brolgac on Linux on x86-64 can build a program that runs on Windows on x86-64, and brolgac on Linux on aarch64 one that runs on Windows on aarch64. The program is linked with MinGW-w64 or llvm-mingw, and needs nothing installed on the Windows machine. brolgac itself does not run on Windows yet ([#486](https://github.com/brolgac/brolga/issues/486)).

No download carries the runtime for Windows yet, so you build brolgac and that runtime from source.

## What you need

On Linux on x86-64, beside what the README lists for building from source:

- MinGW-w64's C compiler, `x86_64-w64-mingw32-gcc`, on the `PATH`. On Debian or Ubuntu: `sudo apt install gcc-mingw-w64-x86-64`.
- Rust's Windows target: `rustup target add x86_64-pc-windows-gnu`.

## Build the compiler and the runtime for Windows

In a checkout of this repository:

```
cargo build --release -p brolgac -p brolga-rt
cargo build --release -p brolga-rt --target x86_64-pc-windows-gnu
```

The second command writes the runtime for Windows to `target/x86_64-pc-windows-gnu/release/libbrolga_rt.a`.

## Build a program

Compile your classes with `javac` as usual, then name the target and the runtime for it:

```
javac -d classes Hello.java
target/release/brolgac -cp classes --main Hello \
    --target=x86_64-pc-windows-gnu \
    --runtime=target/x86_64-pc-windows-gnu/release/libbrolga_rt.a \
    -o hello.exe
```

Copy `hello.exe` to a Windows machine and run it. Under WSL 2 it also runs from the Linux shell: `./hello.exe`.

`brolgac --settings hello.exe` shows what a program was built for, on the line `target = "x86_64-pc-windows-gnu"`. `--check` takes `--target` too, and then reports what a build for Windows would refuse. `--run` runs the program on the machine brolgac is on, so it takes no `--target`.

A program for Windows is built for the baseline CPU level, x86-64-v2. `--target-cpu=native` means the CPU of the machine brolgac is on, so a build with `--target` refuses it.

## What differs on Windows

- **Sockets are missing.** A program that reaches `java.net` sockets does not build: the build reports `SocketsUnsupported` (`brolgac --explain SocketsUnsupported`).
- **Paths are in the Unix style.** A program sees one tree: `C:\Users\me` is `/c/Users/me`, and `\\host\share\file` is `/unc/host/share/file`. `user.dir`, `user.home` and `java.io.tmpdir` have that form. A path written the Windows way opens the right file, but `Path.of("C:\\x").isAbsolute()` is false.
- **The file system is Windows's.** A name is found whatever its case, a file has one read-only flag and no permission bits, a file time has units of 100 ns, and making a symbolic link needs developer mode or an elevated process.
- **A colon in a name means a stream.** On NTFS `folder\C:foo` is the stream `foo` of a file `C`, so `Files.writeString(folder.resolve("c:foo"), …)` makes a file `c` that looks empty. A JVM on Windows reads `c:foo` as `foo` on drive C, and writes `folder\foo` when the folder is on that drive.
- **`FileOutputStream` writes over a hidden file.** A JVM on Windows refuses to, though its `Files.writeString` and `Files.newOutputStream` do not, and neither do they here.
- **A folder's stream is a plain one.** `Files.newDirectoryStream` gives no `SecureDirectoryStream`, as on a JVM on Windows, because Windows opens no name relative to an open folder.
- **A junction is a folder.** `Files.walkFileTree` goes through a junction and a delete of the tree deletes what lies behind it, as on a JVM on Windows. `BasicFileAttributes.isOther` is false for one, where a JVM says true.
- **C's `long` has 32 bits.** `Linker.canonicalLayouts` gives `long` and `unsigned long` four bytes and `wchar_t` two, as Windows has them.
- **Ctrl+C can wait for a write.** A program with a shutdown hook whose main thread waits in a write, to a full pipe for one, does not run the hook until the write returns. On Linux the write is interrupted.
- **The load address depends on your linker.** With GNU ld 2.44 or newer, Windows loads the program at an address it picks for each run. With an older GNU ld, as in Ubuntu 24.04, the program loads at one fixed address. It runs either way.

## Windows on aarch64

brolgac on Linux on aarch64 builds for Windows on aarch64, and not for Windows on x86-64: a compiler builds for the kind of processor it runs on. The steps are the ones above with other names:

- The linker is llvm-mingw's `aarch64-w64-mingw32-clang`, on the `PATH`. Debian and Ubuntu have no package of it; [llvm-mingw's releases](https://github.com/mstorsjo/llvm-mingw/releases) have a build for Linux on aarch64.
- Rust's target is `aarch64-pc-windows-gnullvm`, which is also the name `--target` takes and the folder under `target/` that holds the runtime.

A program for it is built for the baseline CPU level, armv8.0-a, and Windows loads it at an address it picks for each run. No workflow runs these programs: the fixture sweep was run by hand, under WSL 2 on Windows 11 on aarch64. Calls to C work as on Linux on aarch64, where C cannot call back. A C function that takes a variable number of arguments gets them as Windows passes them there, with no floating-point register used. The default lookup searches `msvcrt.dll`, which has `sprintf` there and no `snprintf`.

`experiments/windows-sweep/README.md` has the comparison of the test programs with the JVM, and `docs/research/2026-12-23-windows-mingw-target.md` says how the port works.
