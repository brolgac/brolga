# Building a Windows program

Experimental. These are the ways to build a program that runs on Windows ([#486](https://github.com/brolgac/brolga/issues/486)):

- **On Windows**, with brolgac's archive for Windows. You need a JDK for `javac`. You don't need WSL 2, Visual Studio or MinGW-w64.
- **On Linux** on x86-64, linked with MinGW-w64.
- **On Linux** on aarch64, for Windows on aarch64, linked with llvm-mingw ([below](#windows-on-aarch64)).

Each way the program needs nothing installed on the machine it runs on.

## On Windows

No release has an archive for Windows yet. `python3 scripts/dist.py --target x86_64-pc-windows-gnu` builds two on Linux (`scripts/windows_link.py fetch` first, once):

| Archive | Size | Linker |
| --- | --- | --- |
| `brolgac-VERSION-x86_64-pc-windows-gnu.zip` | about 58 MB | It has LLD in it, so there is nothing else to install |
| `brolgac-VERSION-x86_64-pc-windows-gnu-no-lld.zip` | about 21 MB | It uses the `ld.lld.exe` on your `PATH`, which [LLVM for Windows](https://github.com/llvm/llvm-project/releases) has in its `bin` folder |

They are the same otherwise.

Unpack one of them into a folder of your choice and put its `bin` folder on your `PATH`. In a Command Prompt:

```
javac --release 25 -d classes Hello.java
brolgac -cp classes --main Hello -o hello.exe
hello.exe
```

- `-cp` takes entries separated by `;`, as `java` does on Windows, and `\` or `/` in a path.
- `--check` and `--run` work as on Linux. `--target-cpu=native` builds for the CPU of your machine.
- Without `-o` the program is `a.exe`.
- The libraries that go into every program are in `lib\brolgac\windows-link`, and so is LLD in the larger archive. When LLD is there, brolgac looks for no other linker.
- Windows may warn before it starts `brolgac.exe`, because the file is not signed.
- A build that is stopped can leave a folder `brolgac-link-...` in your temporary folder, which you can delete.
- Working on brolgac itself needs Linux, macOS or WSL 2.

## On Linux: what you need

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

`brolgac --settings hello.exe` shows what a program was built for, on the line `target = "x86_64-pc-windows-gnu"`. `--check` takes `--target` too, and then reports what a build for Windows would refuse. `--run` runs the program on the machine brolgac is on, so it takes no `--target`. On Windows itself no option is needed.

A program for Windows is built for the baseline CPU level, x86-64-v2. `--target-cpu=native` means the CPU of the machine brolgac is on, so a build with `--target` refuses it.

## What differs on Windows

- **Sockets are missing.** A program that reaches `java.net` sockets does not build: the build reports `SocketsUnsupported` (`brolgac --explain SocketsUnsupported`).
- **Paths are in the Unix style.** A program sees one tree: `C:\Users\me` is `/c/Users/me`, and `\\host\share\file` is `/unc/host/share/file`. `user.dir`, `user.home` and `java.io.tmpdir` have that form. A path written the Windows way opens the right file, but `Path.of("C:\\x").isAbsolute()` is false.
- **A library is looked for in the current folder only.** `System.loadLibrary("probe")` looks for `probe.dll` in the current folder, unless `java.library.path` names others, as in `-Djava.library.path=C:\libs;D:\more` in `JAVA_TOOL_OPTIONS`. A `;` separates the folders of that list. In a list without one a `:` does, except after a drive letter that starts a folder and has `\` or `/` after it. `LD_LIBRARY_PATH` is not read. The name must not contain `/` or `\`. `System.load` takes an absolute path in either form.
- **The file system is Windows's.** A name is found whatever its case, a file has one read-only flag and no permission bits, a file time has units of 100 ns, and making a symbolic link needs developer mode or an elevated process.
- **A colon in a name means a stream.** On NTFS `folder\C:foo` is the stream `foo` of a file `C`, so `Files.writeString(folder.resolve("c:foo"), …)` makes a file `c` that looks empty. A JVM on Windows reads `c:foo` as `foo` on drive C, and writes `folder\foo` when the folder is on that drive.
- **`FileOutputStream` writes over a hidden file.** A JVM on Windows refuses to, though its `Files.writeString` and `Files.newOutputStream` do not, and neither do they here.
- **A folder's stream is a plain one.** `Files.newDirectoryStream` gives no `SecureDirectoryStream`, as on a JVM on Windows, because Windows opens no name relative to an open folder.
- **A junction is a folder.** `Files.walkFileTree` goes through a junction and a delete of the tree deletes what lies behind it, as on a JVM on Windows. `BasicFileAttributes.isOther` is false for one, where a JVM says true.
- **`*` and `?` in an argument stay as they are.** The `java` command on Windows replaces an argument such as `*.txt` with the names of the files it matches. A program built here gets `*.txt`, whichever shell starts it.
- **Arguments keep every character.** A JVM on Windows can turn a character that the machine's code page lacks into `?`. A program built here gets it as it was written.
- **C's `long` has 32 bits.** `Linker.canonicalLayouts` gives `long` and `unsigned long` four bytes and `wchar_t` two, as Windows has them.
- **Ctrl+C can wait for a write.** A program with a shutdown hook whose main thread waits in a write, to a full pipe for one, does not run the hook until the write returns. On Linux the write is interrupted.
- **The load address depends on your linker.** With GNU ld 2.44 or newer, Windows loads the program at an address it picks for each run. With an older GNU ld, as in Ubuntu 24.04, the program loads at one fixed address. It runs either way.

## Windows on aarch64

brolgac on Linux on aarch64 builds for Windows on aarch64, and not for Windows on x86-64: a compiler builds for the kind of processor it runs on. The steps are the ones above with other names:

- The linker is llvm-mingw's `aarch64-w64-mingw32-clang`, on the `PATH`. Debian and Ubuntu have no package of it; [llvm-mingw's releases](https://github.com/mstorsjo/llvm-mingw/releases) have a build for Linux on aarch64.
- Rust's target is `aarch64-pc-windows-gnullvm`, which is also the name `--target` takes and the folder under `target/` that holds the runtime.

A program for it is built for the baseline CPU level, armv8.0-a, and Windows loads it at an address it picks for each run. The workflow that runs the top-level fixtures on Windows once a day runs them on a Windows machine on aarch64 too, built on Linux on aarch64. Calls to C work as on Linux on aarch64, where C cannot call back. A C function that takes a variable number of arguments gets them as Windows passes them there, with no floating-point register used. The default lookup searches `msvcrt.dll`, which has `sprintf` there and no `snprintf`.

brolgac also runs on Windows on aarch64 itself, and links there with the LLD and the libraries of its own archive. `python3 scripts/dist.py --target aarch64-pc-windows-gnullvm` builds that archive on Linux on aarch64 (`scripts/windows_link.py fetch aarch64-pc-windows-gnullvm` first, once). No release has one yet. The workflow that tries the archives for Windows, started by hand, builds these and uses them on a Windows machine on aarch64. There `--target-cpu=native` builds for the CPU of that machine, as on x86-64.

`experiments/windows-sweep/README.md` has the comparison of the test programs with the JVM, and `docs/research/2026-12-23-windows-mingw-target.md` says how the port works.
