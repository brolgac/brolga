# Windows

brolgac builds programs that run on Windows. This is experimental ([#486](https://github.com/brolgac/brolga/issues/486)).

- **[Using brolgac](#using-brolgac)** turns your Java program into an `.exe`.
- **[Building brolgac](#building-brolgac)** makes the compiler itself. No release has Windows support yet, so for now you do this once, before the first program.

Both work on Windows, and on Linux for Windows. brolgac builds for the kind of processor it runs on: x86-64 for x86-64, and ARM64 for ARM64.

## Using brolgac

The program you build needs nothing installed on the machine it runs on.

### On Windows

You need:

- brolgac for Windows, [built on Linux](#the-archives-for-windows). Unpack the archive into a folder of your choice and put its `bin` folder on your `PATH`.
- A JDK, for `javac`.

In a Command Prompt:

```
javac --release 25 -d classes Hello.java
brolgac -cp classes --main Hello -o hello.exe
hello.exe
```

- `-cp` takes entries separated by `;`, as `java` does on Windows, and `\` or `/` in a path.
- Without `-o` the program is `a.exe`.
- `--check` and `--run` work as on Linux. `--target-cpu=native` builds for the CPU of your machine.
- Windows may warn before it starts `brolgac.exe`, because the file is not signed.
- A build that is stopped can leave a folder `brolgac-link-...` in your temporary folder, which you can delete.

### On Linux

WSL 2 counts as Linux. You need:

- brolgac and its runtime for Windows, [built from source](#the-compiler-on-linux).
- A JDK, for `javac`.
- A linker for Windows on your `PATH`:

| Your processor | Linker | Where to get it |
| --- | --- | --- |
| x86-64 | MinGW-w64, `x86_64-w64-mingw32-gcc` | On Debian or Ubuntu: `sudo apt install gcc-mingw-w64-x86-64` |
| ARM64 | llvm-mingw, `aarch64-w64-mingw32-clang` | [llvm-mingw's releases](https://github.com/mstorsjo/llvm-mingw/releases), the build for Linux on ARM64. Debian and Ubuntu have no package of it |

Compile your classes as usual, then name the target and its runtime. On x86-64:

```
javac --release 25 -d classes Hello.java
brolgac -cp classes --main Hello \
    --target=x86_64-pc-windows-gnu \
    --runtime=libbrolga_rt.a \
    -o hello.exe
```

`libbrolga_rt.a` is the runtime for Windows, which you copied here when you [built it](#the-compiler-on-linux). On ARM64, the target is `aarch64-pc-windows-gnullvm`.

Copy `hello.exe` to a Windows machine and run it. Under WSL 2 it also runs from the Linux shell: `./hello.exe`.

- `--check` takes `--target` too, and then reports what a build for Windows would refuse.
- `--run` and `--target-cpu=native` are for the machine brolgac is on, so they can't be used with `--target`. The program runs on any x86-64 processor of level x86-64-v2, or on any ARM64 one (armv8.0-a).
- `brolgac --settings hello.exe` shows what a program was built for, on the line `target = …`.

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
- **On Linux on x86-64, the load address depends on your linker.** With GNU ld 2.44 or newer, Windows loads the program at an address it picks for each run. With an older GNU ld, as in Ubuntu 24.04, the program loads at one fixed address. It runs either way.

On ARM64 there are two more differences:

- **C can't call back into Java yet.** Calls to C work. Linux on ARM64 has the same gap ([#1136](https://github.com/brolgac/brolga/issues/1136)).
- **`snprintf` is missing.** `Linker.nativeLinker().defaultLookup()` looks in `msvcrt.dll`, which has `sprintf` and not `snprintf`.

## Building brolgac

You only need this part until a release has Windows support, or if you work on brolga itself. Building directly on Windows isn't supported, but WSL 2 works well. You can also cross-compile from any Linux host running the desired CPU architecture.

You need:

- What the README lists under "Building from Source".
- The linker for Windows from [the table above](#on-linux).
- Rust's Windows target: `rustup target add x86_64-pc-windows-gnu`, or on an ARM64 machine `rustup target add aarch64-pc-windows-gnullvm`.

Run the commands below in the brolga checkout.

### The compiler on Linux

This gives you a brolgac that runs on Linux and builds programs for Windows:

```
# do this first
cargo build --release -p brolgac -p brolga-rt

# then, on an x86-64 machine:
cargo build --release -p brolga-rt --target x86_64-pc-windows-gnu

# or, on an ARM64 machine:
cargo build --release -p brolga-rt --target aarch64-pc-windows-gnullvm
```

- The first command makes the compiler, `target/release/brolgac`. Put that folder on your `PATH`.
- The second makes the runtime for Windows. Copy it to the folder where you build your program:

```
# on an x86-64 machine
cp target/x86_64-pc-windows-gnu/release/libbrolga_rt.a ~/hello/

# on an ARM64 machine
cp target/aarch64-pc-windows-gnullvm/release/libbrolga_rt.a ~/hello/
```

### The archives for Windows

This gives you a brolgac that runs on Windows itself:

```
# on an x86-64 machine
python3 scripts/windows_link.py fetch x86_64-pc-windows-gnu
python3 scripts/dist.py --target x86_64-pc-windows-gnu

# on an ARM64 machine
python3 scripts/windows_link.py fetch aarch64-pc-windows-gnullvm
python3 scripts/dist.py --target aarch64-pc-windows-gnullvm
```

The first command downloads the linker and the libraries for the archive, and you only ever need to run it once. The second makes two archives in `target/dist`:

| Archive | Size on x86-64 | Linker |
| --- | --- | --- |
| `brolgac-0.3.0-x86_64-pc-windows-gnu.zip` | about 59 MB | It has LLD in it (the copy that ships with Rust), so there is nothing else to install |
| `brolgac-0.3.0-x86_64-pc-windows-gnu-no-lld.zip` | about 22 MB | It uses the `ld.lld.exe` on your `PATH`, which [LLVM for Windows](https://github.com/llvm/llvm-project/releases) has in its `bin` folder |

They are the same otherwise. Copy one to your Windows machine and continue with [Using brolgac on Windows](#on-windows).

The libraries that go into every program are in `lib\brolgac\windows-link`, as well as LLD in the bundled archive.

## More about the port

`experiments/windows-sweep/README.md` has the comparison of the test programs with the JVM, and `docs/research/2026-12-23-windows-mingw-target.md` says how the port works.
