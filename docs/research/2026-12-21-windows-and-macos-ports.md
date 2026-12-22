# What do Windows and macOS ports need?

Written 2026-12-21 on branch `ports-survey-382` from `main` at `e78417d`, for issue #382. Nothing here is implemented. One small crate was compiled to assembly (2.1), and nothing was run. Line numbers are at that commit. Words in square brackets name sources in section 7. **unchecked** marks a claim with no primary source.

Short file names are under `crates/brolga-rt/src/` for the runtime and `crates/brolgac/src/` for the compiler. Other files have their full path.

## Question

- Which parts of the runtime, the compiler and the library depend on Linux?
- What do macOS and Windows offer instead?
- How large is each piece, in what order, and what proves a port possible?
- What should sockets (#51, #163) and threads (#49) keep behind one boundary now?

## Summary

- **macOS** has a settled plan (#485, #522 to #528, macOS 15, Apple M1). The size is L.
- **Windows** is on x86-64 only (#486). The size is XL.
- **The collector's stack walk is the main unknown.** It reads a frame-pointer chain that Rust functions do not form on Windows x64 (2.1).
- **Unwind tables are missing.** Windows x64 requires them [ms-seh]. Cranelift writes none into COFF objects and its JIT registers none [cl].
- **Windows has no readiness wait that covers pipes, files and the console together.** The wait boundary for #163 should allow an operation that completes, as well as a descriptor that becomes ready.
- **The first Windows piece** is a small experiment that walks generated and Rust frames on Windows (section 6).

## 1. macOS

### 1.1 Plan

| Order | Issue | Result | Size |
| --- | --- | --- | --- |
| 1 | #522 | Runtime and compiler compile for `aarch64-apple-darwin`, checked on Linux | M |
| 2 | #523 | Mach-O objects and Apple's linker, checked on Linux | M |
| 3 | #524 | A hello program builds and runs on a Mac, compiled and with `--run` | M |
| 4 | #525 | Signals, waits, interrupt timers, non-blocking writes | L |
| 5 | #526 | Files, paths, host facts | M |
| 6 | #527 | Test suites pass on macOS against OpenJDK 25 | L |
| 7 | #528 | Release archive installs by hand and with mise | M |

- A running program comes third, so that two untested assumptions are tried early. They are that Apple's linker accepts Cranelift's objects and that `--run` can make code executable.
- #483 (a fixed aarch64 CPU level) has no size label. This record puts it at S. On macOS the level is Apple M1.
- Out of scope are Intel Macs and cross-compiling.

### 1.2 What depends on Linux

| Area | Linux use | macOS replacement |
| --- | --- | --- |
| Build | Frame-pointer flag (`.cargo/config.toml:1-5`), guard (`crates/brolga-rt/src/gc.rs:22`) | Name the Darwin target in both |
| Stack bounds | `pthread_getattr_np`, `AT_EXECFN` (`limits.rs:321`) | `pthread_get_stackaddr_np`, `pthread_get_stacksize_np`, `pthread_main_np` [libc] |
| Memory | `MAP_NORESERVE`, `MAP_STACK` (`tasks.rs:305`) | `libc` has no `MAP_STACK` for Apple [libc]. Page size is read at run time [apple-arch] |
| Waits | `ppoll` with a signal mask (`shutdown.rs:554`) | `pselect` or `kqueue`. Apple documents that `poll` does not support devices [man] |
| Interrupt timers | `timer_create`, `SIGEV_SIGNAL` (`shutdown.rs:1278`) | No POSIX timers. A helper thread with `pthread_kill` is one option |
| Writes | `pwritev2(RWF_NOWAIT)` (`shutdown.rs:729`, `:1468`) | `MSG_DONTWAIT` for sockets. Pipes need a wait followed by a write of at most `PIPE_BUF`, which is 512 [libc] |
| Files | `statx`, `renameat2`, `O_PATH`, `AT_EMPTY_PATH` | `stat`, `renameatx_np`, `O_SYMLINK` or `O_EVTONLY` [man-open], `fstat` |
| Library paths | `/proc/self/mountinfo`, `/proc/self/fd` | `getmntinfo` [man-mnt], a held descriptor |
| Privilege | `getauxval(AT_SECURE)` (`privilege.rs:23`) | `issetugid` [man-suid] |
| Objects | ELF section names and rewriting (`crates/brolgac/src/lib.rs:1959`) | Mach-O `segment,section`, 16 bytes each [cl] |
| Linker | `cc` with GNU `ld` options (`lib.rs:1910-1930`) | `-dead_strip`, `-u _symbol`, `-S -x` [ld] |
| Object handover | `memfd_create` and `/proc` (`object_file.rs:67-99`) | A file in a private staging folder |
| Calling convention | None | Cranelift picks `AppleAarch64` and never allocates `x18` [cl] |

The stack walk and the task switch need little. Apple requires `x29` to hold a valid frame record [apple-abi]. Section 2.2 records a limit of Mach-O unwind tables that matters to #523.

### 1.3 Claims an earlier survey left unchecked

A survey of the runtime and compiler for macOS, made on 2026-12-21, marked these claims unchecked.

| Claim | Result |
| --- | --- |
| `pthread_get_stackaddr_np` returns the high end of the stack | Confirmed [pthread] |
| `SIGBUS` is 10 | Confirmed [libc]. Which signal a guard page raises is **unchecked** |
| `getrlimit(2)` offers no `RLIMIT_AS` | The man page does not list it [man-rlimit]. Kernel behaviour is **unchecked** |
| Apple silicon pages are 16 KiB | **unchecked**. Apple says only to read the size at run time |
| Memory order is weak | Confirmed [apple-arch] |
| `fchmodat` with `AT_SYMLINK_NOFOLLOW` changes a link's mode | Confirmed [man-chmod] |
| `O_SYMLINK`, `O_EVTONLY`, `O_SEARCH` exist, with no `O_PATH` among the flags | Confirmed [man-open] |
| `DYLD_INSERT_LIBRARIES` can stand in for `LD_PRELOAD` in test shims | The variable is documented [dyld] |
| The linker signs arm64 output ad hoc and derives the UUID from the content | Confirmed for `ld-classic` [ld]. The current linker is **unchecked** |
| Changing signed code in place breaks it | Confirmed [apple-update]. An output is written to a new file and renamed over the old one |
| `--run` may make pages executable without `MAP_JIT` | **unchecked**. Apple silicon forbids a thread to write and run one region at once, and requires `sys_icache_invalidate` [apple-jit]. The hardened runtime also requires the `allow-jit` entitlement |
| AddressSanitizer and LeakSanitizer work on arm64 | ASan lists the target and LeakSanitizer does not [rust-san] |
| mise picks a release asset by OS and architecture | Confirmed [mise] |
| `sym` in naked assembly adds the `_` prefix | **unchecked** |
| ACLs are not extended attributes | **unchecked** |
| Zone detection through `/etc/localtime` works | **unchecked** |
| A JVM's `os.name`, default locale and `java.io.tmpdir` values | **unchecked**. #526 probes them |
| Quarantine and Gatekeeper behaviour for a downloaded archive | **unchecked** |
| macOS has no Linux-style file capabilities | **unchecked** |
| `-lm -ldl -lpthread` are harmless | **unchecked** |
| A JVM's default thread stack on arm64 | 2048 KB [java] |

### 1.4 Where tests run

- GitHub's `macos-15` arm64 runner is free for public repositories. It has 3 M1 cores, 7 GB and 14 GB of disk [gh].
- It offers no nested virtualization [gh-mac], so the Linux containers that hold third-party programs cannot run there. The corpus and `jtreg` tiers give no macOS evidence.
- Debugging signals and the JIT needs a Mac at hand.

## 2. Windows

The target assumed here is `x86_64-pc-windows-msvc`, on Windows 10 or later [rust-win].

The `libc` crate offers none of `pthread`, `sigaction`, `mmap` or `ppoll` for Windows [libc]. The runtime's dependency rule (`libc` and `libm` only) makes the Win32 declarations a decision (5.1).

### 2.1 Stack walk

| Fact | Source |
| --- | --- |
| The walk reads `[fp]` as the caller's frame pointer and `[fp+8]` as the return address (`gc.rs:1708`) | code |
| It starts from `rbp` inside runtime frames (`gc.rs:912`) | code |
| On Windows x64, unwind data gives the frame register as `RSP` plus 0 to 240 bytes, so it need not point at the saved frame pointer | [ms-seh] |
| LLVM 23.1.5 therefore emits `lea rbp, [rsp+offset]` there, where Linux gets `mov rbp, rsp` | [llvm] |
| Cranelift's own frames keep `push rbp; mov rbp, rsp` | [cl] |

A compile shows it. The source below was built with rustc 1.100.1, the pinned toolchain, with `-O -C force-frame-pointers=yes --emit asm`, for Windows and for Linux.

```rust
#![crate_type = "lib"]
extern "C" { fn sink(p: *mut u64); }

#[no_mangle]
pub extern "C" fn plain_call(p: *mut u64) { unsafe { sink(p); sink(p) } }

#[no_mangle]
pub extern "C" fn with_locals(a: u64, b: u64, c: u64) -> u64 {
    let mut buffer = [a; 24];
    unsafe { sink(buffer.as_mut_ptr()) };
    unsafe { sink(buffer.as_mut_ptr().wrapping_add(1)) };
    buffer[3].wrapping_add(b).wrapping_mul(c)
}
```

The prologues are written here in Intel syntax.

| Function | Target | Prologue |
| --- | --- | --- |
| `plain_call` | Windows | `push rbp; push rsi; sub rsp, 40; lea rbp, [rsp+32]` |
| `plain_call` | Linux | `push rbp; mov rbp, rsp; push r14; push rbx` |
| `with_locals` | Windows | `push rbp; push rsi; push rdi; push rbx; sub rsp, 232; lea rbp, [rsp+128]` |
| `with_locals` | Linux | `push rbp; mov rbp, rsp; push r15; push r14; push r12; push rbx; sub rsp, 192` |

| On Windows | `[rbp]` | `[rbp+8]` | Saved `rbp` | Return address |
| --- | --- | --- | --- | --- |
| `plain_call` | Alignment padding | Saved `rsi` | `[rbp+16]` | `[rbp+24]` |
| `with_locals` | Inside `buffer` | Inside `buffer` | `[rbp+128]` | `[rbp+136]` |

- Neither Windows frame forms a link, and `force-frame-pointers` does not change that. A function with no locals of its own is enough to break the chain.
- By LLVM's rule, a Rust frame links only when it saves no other register and allocates at most 128 bytes [llvm].
- Calls from Java to Java stay linked. The walk starts inside the runtime, and it also meets Rust frames at class initialization, shutdown hooks and tasks.

| Option | Cost |
| --- | --- |
| Unwind with tables, through `RtlVirtualUnwind` [ms-unwind] | Java frames need `.pdata` and `.xdata`, in objects and in the JIT |
| Record the Java frame pointer and return address at each entry into the runtime | A change to codegen or to every entry point, on the allocation path |

The choice is a design decision for the port. Either one must also cover frames where the runtime calls back into Java.

`limits.rs:307-311` uses the same register as an approximate stack pointer. In LLVM's code it is at most 128 bytes above the stack pointer [llvm].

On Windows arm64 the ABI requires the `x29` chain [ms-arm64]. That target is out of scope (#486).

### 2.2 Unwind tables and structured exceptions

| Today | Windows |
| --- | --- |
| Java exceptions are a pending flag, with no unwinding | Unchanged |
| No handler for `SIGSEGV`. Null and stack checks are in software | Unchanged |
| Objects carry no unwind tables | Every function that allocates stack or calls another needs `.pdata` and `.xdata` [ms-prolog] |
| `cranelift-object` | Silently writes no unwind tables for COFF [cl] |
| `cranelift-jit` | Never calls `RtlAddFunctionTable`, which Microsoft requires for generated code [cl] [ms-seh] |

Cranelift can produce the `winx64` unwind bytes (`UnwindInfo::emit`) [cl]. Brolga would write the sections and register the JIT tables itself, or change Cranelift upstream. Without the tables, debugging and exception handling are unreliable [ms-seh], whatever the collector does.

For Mach-O (#523), `cranelift-object` returns an error for a PC-relative pointer in `.eh_frame`, and `finish` turns that error into a panic (`unwind.rs`, `backend.rs`) [cl]. Cranelift's own frame records use absolute pointers, which is the `gimli` default [gimli], so turning `unwind_info` on should not reach the panic. Brolga leaves it off today (`codegen.rs:372-381`). Whether it works with Apple's linker is **unchecked**.

### 2.3 Stack limits and probes

| Linux use | Windows replacement |
| --- | --- |
| `pthread_getattr_np`, `AT_EXECFN`, `RLIMIT_STACK` (`limits.rs:321`) | `GetCurrentThreadStackLimits` [ms-limits] |
| `gettid` against `getpid` (`limits.rs:273`) | The same call serves every thread |
| Growing the main stack under `RLIMIT_AS` (`limits.rs:188`, decision 0162) | The reserve is fixed at creation and pages are committed as a guard page is touched [ms-stack] |
| Default stack of 1 MiB (`limits.rs:58`) | The linker reserves 1 MB by default [ms-stack]. A JVM's default "depends on virtual memory" [java], so it needs a probe |
| Stack overflow report | `SetThreadStackGuarantee` keeps room for a handler [ms-guar] |

**Probes are new work.** A frame larger than 4 KiB must touch its pages in order [ms-prolog]. Brolga sets no probe option, so Cranelift emits none (`codegen.rs:190-204`). Windows needs `enable_probestack` with `probestack_strategy=inline` [cl].

### 2.4 Thread stacks

| Linux use | Windows |
| --- | --- |
| `mmap` of a task stack with a guard page (`tasks.rs:305`, `:333`) | `VirtualAlloc` with a guard page, or a fiber [ms-fiber] |
| Switch saving `rbx`, `rbp`, `r12` to `r15`, with arguments in `rdi` and `rsi` (`tasks.rs:1710`) | `rdi`, `rsi` and `xmm6` to `xmm15` are also preserved, and arguments arrive in `rcx` and `rdx` [ms-call] |
| No per-thread stack bounds to update | The thread block records stack bounds. Microsoft documents that structure as subject to change [ms-teb] |

`CreateFiberEx` and `SwitchToFiber` handle the registers and the stack, but hide the suspended frame that the collector reads (`tasks.rs:1666-1678`). A port either records that frame before each switch or keeps its own switch.

### 2.5 Signals and console events

| Linux use | Windows |
| --- | --- |
| `sigaction` for `SIGHUP`, `SIGINT`, `SIGTERM` (`shutdown.rs:50`, `:150-164`) | `SetConsoleCtrlHandler` [ms-ctrl] |
| A handler interrupts the Java thread | The handler runs on a new thread [ms-handler] |
| Exit status 128 plus the signal | A JVM's status for each event needs a probe |
| `SIGPIPE`, `SIGXFSZ` (`shutdown.rs:54`) | No such signals. A write returns an error |
| `_exit` from the handler (`shutdown.rs:100`) | `ExitProcess`, which the default handler calls [ms-ctrl] |

- `SIGINT` is not supported for Win32 applications, and `SIGTERM` is never generated [ms-crt-signal].
- On close, logoff and shutdown the process has about 5 seconds after the handler starts. Ctrl+C and Ctrl+Break have no limit [ms-handler].
- A second thread in the handler meets the runtime's rule that one thread runs Java code. The handler should only record the event and wake the Java thread. It must not return early for a close event.

### 2.6 Waits, timers and writes

| Linux use | Windows |
| --- | --- |
| `ppoll` (`shutdown.rs:509`, `:554`, `:1625`, `tasks.rs:2116`) | `WaitForMultipleObjects`, whose list of waitable objects has no pipes or files [ms-wait]. `WSAPoll` is for sockets only [ms-wsapoll] |
| Waiting on a redirected standard stream | Anonymous pipes do not support overlapped I/O [ms-pipes]. `PeekNamedPipe` can ask what is readable [ms-peek] |
| Console input | The handle is waitable, and signals on any input record [ms-console] |
| Per-signal timers that interrupt a call (`shutdown.rs:1278`) | `CancelSynchronousIo` or `CancelIoEx` [ms-cancel], with a waitable timer [ms-timer] |
| `pwritev2(RWF_NOWAIT)` (`shutdown.rs:729`) | No documented equivalent for anonymous pipes. A helper thread is the likely answer |
| `pause` (`shutdown.rs:314`, `:963`, `tasks.rs:1275`) | A wait on an event |
| `clock_gettime(CLOCK_MONOTONIC)` (`tasks.rs:271`) | Rust's `std::time::Instant`, or `QueryPerformanceCounter` [ms-qpc] |
| Holding signals around a sequence with `pthread_sigmask` (`shutdown.rs:179`, `:539`, `:975`) | A flag or lock that the control handler's thread respects |

### 2.7 Memory

| Linux use | Windows |
| --- | --- |
| `mmap` for the heap (`gc.rs:457`) | `VirtualAlloc` [ms-valloc] |
| Unmapping one block of a larger mapping (`gc.rs:401-406`, `:433`) | `MEM_RELEASE` frees only a whole reservation [ms-vfree]. Use one reservation per block, or `MEM_DECOMMIT`, which keeps the address space |
| Untouched pages cost nothing | Committed pages count against the system commit limit. Reserve and commit are separate steps [ms-valloc] |
| `sysconf` for physical memory and page size (`gc.rs:1621`, `tasks.rs:279`) | `GlobalMemoryStatusEx` [ms-memstatus], `GetSystemInfo` [ms-sysinfo] |

The out-of-memory behaviour needs a new design check on Windows, because the cushion (`gc.rs:375-445`) returns single blocks to the system.

### 2.8 Files and paths

**Runtime** (`fs.rs`)

| Linux use | Windows |
| --- | --- |
| Descriptors, `openat`, `unlinkat`, `O_PATH` (`fs.rs:238`, `:1658`) | Handles and full paths. Win32 has no open relative to a folder handle (**unchecked**) |
| `statx` (`fs.rs:901`) | `GetFileInformationByHandleEx` [ms-fileinfo] |
| `renameat2(RENAME_NOREPLACE)` (`fs.rs:1004`) | `MoveFileExW` without the replace flag [ms-move] |
| Removing or renaming an open file | Needs `FILE_SHARE_DELETE` on every open, or it fails with a sharing violation [ms-createfile] |
| Modes, owners, `chmod`, `chown`, `getpwuid_r` (`fs.rs:340`, `:1592`) | Access control lists. A Windows JVM is likely to have no POSIX attribute views (**unchecked**) |
| `symlink` (`fs.rs:1059`) | `CreateSymbolicLinkW`, which needs elevation or Developer Mode [ms-symlink] |
| Extended attributes (`fs.rs:1072`) | NTFS streams [ms-streams]. Which of them a JVM copies is **unchecked** |
| `statvfs` (`fs.rs:474`) | `GetDiskFreeSpaceExW` [ms-diskfree] |
| `opendir`, `realpath` (`fs.rs:1359`, `:1323`) | `FindFirstFileW` [ms-find], `GetFinalPathNameByHandleW` [ms-final] |
| `futimens`, `utimensat` (`fs.rs:432`, `:1500`) | `SetFileTime` [ms-filetime] |
| `link` (`fs.rs:1547`) | `CreateHardLinkW` [ms-hardlink] |
| `access`, `mkdir`, `ftruncate`, `readlink` (`fs.rs:764`, `:780`, `:1338`, `:1299`) | `std::fs` or the matching Win32 call |
| `fcntl` to keep descriptors above 2 and to read their flags (`fs.rs:151`, `:1945`) | Handles have no numbers. The standard streams need their own handling |
| `errno` through `__errno_location` (`fs.rs:169`, `shutdown.rs:1339`) | `GetLastError`, with its own mapping to Java's exceptions |
| `OsStrExt` for bytes (`host.rs:7`, `launcher_options.rs:20`) | Conversion from UTF-16 |
| Paths as bytes | UTF-16 for the wide functions |

`std` covers much of this. The hazard is in the operations that hold a folder open to stop a swap between check and use. Those need their own review.

**Names** [ms-names] [ms-maxpath]

- Both `\` and `/` separate components, drive letters and UNC prefixes exist, and `C:file` is relative to a drive's current folder.
- `CON`, `NUL`, `COM1` and similar names are devices, with or without an extension.
- Names are usually compared without case.
- Paths over 260 characters need the `\\?\` prefix or both a registry setting and a manifest.

**Library**

| Linux use | Windows |
| --- | --- |
| `Path.of` returns `UnixPath` (`jstdlib/java/nio/file/Path.java:11`) | A `WindowsPath`, file system and provider |
| `UnixFileSystem` and six sibling classes | Windows counterparts |
| `File.separator` `/`, path separator `:`, root `/` (`classlib/src/java/io/File.java:35-38`, `:175`) | Host values |
| `split("/")` (`jstdlib/brolga/internal/RealPaths.java:81`) | Host rules |
| `file.separator`, `path.separator`, `java.io.tmpdir` (`jstdlib/java/lang/System.java:160-162`) | Host values |
| `/proc/self/mountinfo`, `/proc/self/fd` (`jstdlib/java/nio/file/Files.java:861`, `jstdlib/java/nio/file/FileCopying.java:554`) | Volume functions, a held handle |
| `/etc/mime.types` (`jstdlib/java/nio/file/HostContentTypes.java:28`) | The registry (**unchecked** what a JVM reads) |

The library should stay one library (#526). `Path.of` must then pick a platform, and a run-time choice keeps both sets of classes in every program. Keeping one set needs the compiler to treat the host as a constant. That may need a compiler change.

### 2.9 Text, time and host facts

| Linux use | Windows |
| --- | --- |
| `println` writes `\n` (`jstdlib/java/io/PrintStream.java:188`, `:214`) | `line.separator` |
| `BufferedWriter` holds `"\n"` (`classlib/src/java/io/BufferedWriter.java:35`) | `line.separator` |
| `lineSeparator()` returns `"\n"` (`jstdlib/java/lang/System.java:76`) | `"\r\n"` |
| Arguments from C `main` in the locale's codeset (`lib.rs:3887`) | `main` receives code page bytes. `wmain` receives UTF-16 [ms-wmain] |
| `setlocale`, `nl_langinfo`, `LANG` (`stdio.rs:204`, `locale.rs:92`, `:186`) | Windows locale and code page functions (**unchecked** which) |
| `write` to descriptors 1 and 2 | `WriteFile` [ms-writefile]. The C runtime's text mode would turn `\n` into `\r\n` [ms-write] |
| `localtime_r` (`host.rs:186`) | `GetDynamicTimeZoneInformation` [ms-tz] |
| `/etc/localtime`, `/usr/share/zoneinfo` (`jstdlib/java/util/DefaultZone.java:32`, `:145`) | Map the Windows zone name to an IANA name with CLDR's table [cldr] |
| `uname` (`host.rs:68`) | Version functions [ms-version] |
| `getpwuid_r` (`host.rs:126`) | `GetUserProfileDirectoryW` [ms-profile] |
| `getrandom` (`host.rs:162`) | `ProcessPrng` [ms-prng] |
| `sched_getaffinity`, cgroups (`processors.rs:10`, `:44`) | `GetProcessAffinityMask` [ms-affinity], job object limits [ms-job] |
| `getauxval(AT_SECURE)` (`privilege.rs:23`) | No direct equivalent. It needs a design and an adversarial review |
| `termios`, `isatty` (`console.rs:28`, `:56`) | `GetConsoleMode` [ms-getmode], `SetConsoleMode` [ms-mode] |
| `ioctl(FIONREAD)` (`stdio.rs:179`) | `PeekNamedPipe` or the file size |

### 2.10 COFF objects

| Topic | Today | Windows |
| --- | --- | --- |
| Format | ELF | `cranelift-object` can write COFF [cl] |
| Removing unused code | One section per function, `--gc-sections` | `link /OPT:REF` removes only COMDAT sections [ms-opt]. `cranelift-object` creates none [cl]. Comdats must be added, or every method stays |
| Identical code folding | None | On by default without `/DEBUG`, and it can change the names a stack trace shows. Use `/OPT:NOICF` [ms-opt] |
| Dropped-code list (`lib.rs:1924`, `:2013`) | `--print-gc-sections` | `link /VERBOSE` output, parsed anew |
| Settings section (`project.rs:20`) | `.brolga.settings` | Images keep 8 characters of a section name [ms-pe]. A shorter name is needed |
| Keeping the settings symbol (`lib.rs:1916`) | `--undefined=` | `/INCLUDE:` [ms-include] |
| Position-independent loads | GOT | `object` turns them into pointer stubs [object] |
| Removed-method stubs (`codegen/removed_entries.rs:87`) | Arguments in `edi` and `rsi` | Must use `ecx` and `rdx`. `rsi` is preserved on Windows [ms-call] |
| Reproducible bytes | Yes | No documented linker option was found (**unchecked**) |

On arm64, `cranelift-object` panics on the page relocations for COFF [cl]. That target is out of scope.

### 2.11 Calling convention

- Cranelift picks `WindowsFastcall` from a Windows triple, with argument registers, preserved registers and unwind records for it [cl].
- The runtime's `extern "C"` follows the same convention on that target.
- Hand-written code is the exception. It is the task switch (2.4), the removed-method stubs (2.10), the stack growth assembly (`limits.rs:227`) and the frame pointer reads (`gc.rs:916`).
- Two places name `SystemV` (`jit_cache.rs:493`, `codegen/pending_check.rs:300`). Both are in test modules.

### 2.12 Compiler and tools

| Linux use | Windows |
| --- | --- |
| `cc` (`lib.rs:1910`) | `link.exe`, found through the registry or `vswhere`, as `find-msvc-tools` does [fmt] |
| `-lm -ldl -lpthread` (`lib.rs:1930`) | Windows system libraries |
| `libbrolga_rt.a` (`main.rs:1128`) | `brolga_rt.lib` |
| `memfd_create`, `/proc` (`object_file.rs:67-99`) | A file in a private staging folder |
| `O_PATH`, `cp` to a `/proc` path, mode `0700`, `/tmp` (`output.rs:39-147`) | Access lists and `GetTempPath2W` [ms-temp] |
| Class path split on `:` (`classpath.rs:260`, `stdlib.rs:376`) | `;` |
| `OsStrExt`, `PermissionsExt`, `O_NOFOLLOW` (`cli.rs:15`, `codegen.rs:20`, `stdlib.rs:13-14`, `:440`) | `std::os::windows`, or portable code |
| Finding `javac` by its executable mode bits (`stdlib.rs:733`) | Finding `javac.exe` by name |
| `rlimit` and `flock` in the fuzzer (`crates/brolga-fuzz/src/driver.rs:7`, `crates/brolga-fuzz/src/progress.rs:166`) | Job objects [ms-job], `LockFileEx` [ms-lockfile]. The fuzzer can wait |

### 2.13 What a developer installs

| Item | Note |
| --- | --- |
| JDK 25 | As on Linux |
| Microsoft's linker, C runtime libraries, Windows SDK | From Visual Studio or its Build Tools |
| A licence | The Build Tools terms require a Visual Studio licence, except for compiling open-source dependencies [vs-lic] |
| The free Community edition | Covers individuals, open-source projects, classroom and research use, and up to 5 users in an organization that is not an enterprise. An enterprise has more than 250 PCs or users, or over 1 million US dollars of yearly revenue [vs-community] |

| Alternative | What it changes |
| --- | --- |
| `x86_64-pc-windows-gnu` with MinGW | No Microsoft licence, and a different runtime library and ABI [rust-gnu] |
| Ship `lld-link` with brolgac | Removes the linker install. The import libraries still come from somewhere |

Section 5.1 recommends the MSVC target.

### 2.14 Where tests run

| Venue | Money | Limits |
| --- | --- | --- |
| GitHub `windows-latest` | Free for public repositories [gh] | 4 cores, 16 GB, 14 GB disk. The image has JDK 25 and Visual Studio [gh-image] |
| A Windows machine or VM | Hardware and a Windows licence | Needed to debug the stack walk and the JIT |

- The differential tests can run on the hosted runner. Their duration there is unknown, and full `just verify` was sized for a larger machine (decision 0044).
- Both workflows use `ubuntu-24.04` and skip private repositories (`.github/workflows/pull-request.yml:15-16`).
- Third-party programs run only under Linux container flags (`scripts/corpus_run.py`). The corpus and `jtreg` tiers would give no Windows evidence.
- `scripts/verify.py` reads `/proc` and cgroups and uses a Linux process setting (`:148`, `:242`, `:923`). `justfile:3` uses `prlimit`.
- Test shims use `LD_PRELOAD`, and tests read `/proc` and decode ELF.

## 3. What a program sees on a Windows JVM

A port must show these, because what runs here runs on a JVM.

| Topic | Documented behaviour | Source |
| --- | --- | --- |
| Line separator | `"\r\n"`. `println` and `newLine` write `line.separator` | [j-system] [j-print] |
| File and path separators | Host values of `file.separator` and `path.separator` | [j-system] |
| Path prefixes | `X:` drives and `\\` UNC | [j-file] |
| Path equality | May ignore case | [j-path] |
| Environment names | Case is typically not significant | [j-system] |
| Deleting an open file | May be impossible | [j-files] |
| File locks | May be mandatory or advisory. #51 brings `FileChannel` | [j-lock] |
| Default charset | UTF-8. `native.encoding` and `stdout.encoding` follow the host | [j-charset] [j-system] |
| Shutdown events | Ctrl+C, close, logoff and shutdown start the hooks. Ctrl+Break dumps threads | [java] |
| `-Xrs` | No console handler is installed | [java] |
| Thread stack size | "depends on virtual memory" | [java] |
| `os.name` | No values are documented. Probe it | [j-system] |
| `java.io.tmpdir`, user name and home | Probe them | [j-system] |

A test that raises a POSIX signal needs a Windows form.

## 4. One boundary for sockets and threads

These are the interfaces to keep, so that neither port redoes #163 or #49. #163 has already agreed that the poller keeps system calls behind an interface.

| Need | Interface | For |
| --- | --- | --- |
| Waiting | `wait(sources, deadline) -> completed, ready, signalled or timed out`, where a source may be a pending operation | #163 |
| Starting and cancelling | `start(read, write, accept, connect or open) -> operation`, and `cancel(operation)` | #163, #51 |
| Non-blocking write | `write_now(handle, bytes) -> written or would block`, in one function | #163 |
| Unpollable work | `run_blocking(job) -> operation`, on a helper thread that touches no Java heap | #163 |
| Handles | An opaque handle type for files, sockets and pipes, with no assumption of a small integer | #51 |
| Stacks | `stack_bounds()`, `map_stack(size)`, `switch(from, to)`, in one module | #49, tasks |
| Stopping a thread for the collector | `frames(thread) -> roots`, with the walk hidden behind it | #49 |
| Process events | `next_event() -> interrupt, terminate or hangup`, fed by signals or a console thread | #49, shutdown |
| Locks and parking | Rust's `std::sync` and `std::thread`, with no futex and no thread identifier calls | #49, #163 |

- A readiness-only interface fits epoll and kqueue but not Windows pipes and files. An epoll backend can report readiness under the wider interface and let the caller finish the operation, so the cost to Linux should be small (untested).
- Helper threads already planned for #163 are the natural fallback on Windows.
- New platform code goes in new modules or at the foot of files, so that Linux binaries keep their bytes. A moved line changes the line numbers in panic messages.

## 5. Windows pieces, sizes and order

| Order | Piece | Size | Needs a Windows machine |
| --- | --- | --- | --- |
| 1 | Stack walk experiment (section 6) | M | Yes |
| 2 | Runtime and compiler compile for the target | L | No, if `cargo clippy --target` works without the SDK (**unchecked**) |
| 3 | COFF objects, comdats, settings section, stubs, linker | L | Partly |
| 4 | Unwind tables, stack probes, stack limits | L | Yes |
| 5 | A hello program, compiled and with `--run` | M | Yes |
| 6 | Memory, task stacks | M | Yes |
| 7 | Console events, waits, timers, writes | XL | Yes |
| 8 | Text, encodings, time zones, host facts | M | Yes |
| 9 | Runtime file operations | L | Yes |
| 10 | Library paths and file system | L | Yes |
| 11 | Test suites and verification scripts | L | Yes |
| 12 | Release and install guide | M | Yes |

The whole port is XL.

Windows should follow macOS. macOS moves most Linux-only code behind platform boundaries (#522, #525, #526), and Windows then adds a third side to each.

### 5.1 Decisions before Windows starts

| Question | Recommendation | Reason |
| --- | --- | --- |
| May the runtime depend on `windows-sys`, or are Win32 functions declared by hand? | Admit `windows-sys`, for Windows targets only | It gives the declarations that `libc` gives on Linux. Its one dependency is `windows-link`, and its licence is MIT or Apache-2.0 [winsys]. Hand-written structure layouts would have no check on Linux |
| Are the Visual Studio terms acceptable for Brolga's users on Windows? | Yes. Target MSVC, ship no Microsoft files, and state the terms in the install guide | MSVC is the platform's own ABI and toolchain [rust-win]. Community covers individuals, open-source projects and small organizations [vs-community]. An enterprise with closed code needs a paid licence, and the guide says so |

## 6. First proof

**Question.** Can the collector find every root when generated frames and Rust frames are mixed on Windows x64?

| Step | Work | Where |
| --- | --- | --- |
| 1 | With `cranelift-jit`, build a function that calls into Rust, which calls a second generated function, which calls Rust again | Windows |
| 2 | From the innermost Rust function, report each generated frame's return address and stack pointer, by one design from 2.1 | Windows |

- The experiment needs no part of the runtime, so it comes before any porting. A hosted runner can run it.
- A pass removes the largest doubt, and it picks between the two designs in 2.1.
- A fail stops the port early.
- The other pieces have a route through documented functions, though writing without blocking is likely to need a helper thread.
- The next proof is piece 5, run with a collection on every allocation and compared with the JVM's output. The stress assertion at `gc.rs:1776-1800` reports a broken chain.

## 7. Sources

### Code and crates

| Tag | Source |
| --- | --- |
| code | This repository at `e78417d` |
| [cl] | `cranelift-codegen`, `cranelift-object` and `cranelift-jit` 0.138.1. `isa/call_conv.rs`, `isa/x64/abi.rs`, `isa/unwind/winx64.rs`, `cranelift-object/src/backend.rs` |
| [object] | `object` 0.40.0, `write/coff/object.rs` |
| [libc] | `libc` 0.2.191 |
| [fmt] | `find-msvc-tools` 0.1.14, `src/find_tools.rs` |
| [gimli] | `gimli` 0.33.0, `src/write/cfi.rs` |
| [winsys] | `windows-sys` 0.61.2, `Cargo.toml` |
| [llvm] | [LLVM 23.1.5, `X86FrameLowering.cpp`](https://github.com/llvm/llvm-project/blob/llvmorg-23.1.5/llvm/lib/Target/X86/X86FrameLowering.cpp), `calculateSetFPREG` and `emitPrologue` |

### Microsoft

| Tag | Page |
| --- | --- |
| [ms-seh] | [x64 exception handling](https://learn.microsoft.com/en-us/cpp/build/exception-handling-x64) |
| [ms-prolog] | [x64 prolog and epilog](https://learn.microsoft.com/en-us/cpp/build/prolog-and-epilog) |
| [ms-call] | [x64 calling convention](https://learn.microsoft.com/en-us/cpp/build/x64-calling-convention) |
| [ms-arm64] | [ARM64 ABI](https://learn.microsoft.com/en-us/cpp/build/arm64-windows-abi-conventions) |
| [ms-unwind] | [RtlVirtualUnwind](https://learn.microsoft.com/en-us/windows/win32/api/winnt/nf-winnt-rtlvirtualunwind) |
| [ms-stack] | [Thread stack size](https://learn.microsoft.com/en-us/windows/win32/procthread/thread-stack-size) |
| [ms-limits] | [GetCurrentThreadStackLimits](https://learn.microsoft.com/en-us/windows/win32/api/processthreadsapi/nf-processthreadsapi-getcurrentthreadstacklimits) |
| [ms-guar] | [SetThreadStackGuarantee](https://learn.microsoft.com/en-us/windows/win32/api/processthreadsapi/nf-processthreadsapi-setthreadstackguarantee) |
| [ms-fiber] | [Fibers](https://learn.microsoft.com/en-us/windows/win32/procthread/fibers) |
| [ms-teb] | [TEB structure](https://learn.microsoft.com/en-us/windows/win32/api/winternl/ns-winternl-teb) |
| [ms-ctrl] | [SetConsoleCtrlHandler](https://learn.microsoft.com/en-us/windows/console/setconsolectrlhandler) |
| [ms-handler] | [HandlerRoutine](https://learn.microsoft.com/en-us/windows/console/handlerroutine) |
| [ms-crt-signal] | [signal](https://learn.microsoft.com/en-us/cpp/c-runtime-library/reference/signal) |
| [ms-wsapoll] | [WSAPoll](https://learn.microsoft.com/en-us/windows/win32/api/winsock2/nf-winsock2-wsapoll) |
| [ms-pipes] | [Anonymous pipe operations](https://learn.microsoft.com/en-us/windows/win32/ipc/anonymous-pipe-operations) |
| [ms-peek] | [PeekNamedPipe](https://learn.microsoft.com/en-us/windows/win32/api/namedpipeapi/nf-namedpipeapi-peeknamedpipe) |
| [ms-console] | [Low-level console input](https://learn.microsoft.com/en-us/windows/console/low-level-console-input-functions) |
| [ms-mode] | [SetConsoleMode](https://learn.microsoft.com/en-us/windows/console/setconsolemode) |
| [ms-cancel] | [CancelSynchronousIo](https://learn.microsoft.com/en-us/windows/win32/fileio/cancelsynchronousio-func) |
| [ms-timer] | [Waitable timer objects](https://learn.microsoft.com/en-us/windows/win32/sync/waitable-timer-objects) |
| [ms-valloc] | [VirtualAlloc](https://learn.microsoft.com/en-us/windows/win32/api/memoryapi/nf-memoryapi-virtualalloc) |
| [ms-vfree] | [VirtualFree](https://learn.microsoft.com/en-us/windows/win32/api/memoryapi/nf-memoryapi-virtualfree) |
| [ms-sysinfo] | [SYSTEM_INFO](https://learn.microsoft.com/en-us/windows/win32/api/sysinfoapi/ns-sysinfoapi-system_info) |
| [ms-createfile] | [CreateFileW](https://learn.microsoft.com/en-us/windows/win32/api/fileapi/nf-fileapi-createfilew) |
| [ms-move] | [MoveFileExW](https://learn.microsoft.com/en-us/windows/win32/api/winbase/nf-winbase-movefileexw) |
| [ms-names] | [Naming files](https://learn.microsoft.com/en-us/windows/win32/fileio/naming-a-file) |
| [ms-maxpath] | [Path length limit](https://learn.microsoft.com/en-us/windows/win32/fileio/maximum-file-path-limitation) |
| [ms-wmain] | [Using wmain](https://learn.microsoft.com/en-us/cpp/c-language/using-wmain) |
| [ms-writefile] | [WriteFile](https://learn.microsoft.com/en-us/windows/win32/api/fileapi/nf-fileapi-writefile) |
| [ms-write] | [_write](https://learn.microsoft.com/en-us/cpp/c-runtime-library/reference/write) |
| [ms-tz] | [GetDynamicTimeZoneInformation](https://learn.microsoft.com/en-us/windows/win32/api/timezoneapi/nf-timezoneapi-getdynamictimezoneinformation) |
| [ms-version] | [Operating system version](https://learn.microsoft.com/en-us/windows/win32/sysinfo/operating-system-version) |
| [ms-prng] | [ProcessPrng](https://learn.microsoft.com/en-us/windows/win32/seccng/processprng) |
| [ms-affinity] | [GetProcessAffinityMask](https://learn.microsoft.com/en-us/windows/win32/api/winbase/nf-winbase-getprocessaffinitymask) |
| [ms-job] | [Job objects](https://learn.microsoft.com/en-us/windows/win32/procthread/job-objects) |
| [ms-temp] | [GetTempPath2W](https://learn.microsoft.com/en-us/windows/win32/api/fileapi/nf-fileapi-gettemppath2w) |
| [ms-opt] | [/OPT](https://learn.microsoft.com/en-us/cpp/build/reference/opt-optimizations) |
| [ms-include] | [/INCLUDE](https://learn.microsoft.com/en-us/cpp/build/reference/include-force-symbol-references) |
| [ms-pe] | [PE format](https://learn.microsoft.com/en-us/windows/win32/debug/pe-format) |
| [vs-lic] | [Visual Studio 2026 Build Tools terms](https://visualstudio.microsoft.com/wp-content/uploads/2026/07/Visual_Studio_2026-License-Diagnostic_and_Build_Tools_ENU-2-1.docx) |
| [ms-wait] | [WaitForMultipleObjects](https://learn.microsoft.com/en-us/windows/win32/api/synchapi/nf-synchapi-waitformultipleobjects) |
| [ms-qpc] | [QueryPerformanceCounter](https://learn.microsoft.com/en-us/windows/win32/api/profileapi/nf-profileapi-queryperformancecounter) |
| [ms-memstatus] | [GlobalMemoryStatusEx](https://learn.microsoft.com/en-us/windows/win32/api/sysinfoapi/nf-sysinfoapi-globalmemorystatusex) |
| [ms-fileinfo] | [GetFileInformationByHandleEx](https://learn.microsoft.com/en-us/windows/win32/api/winbase/nf-winbase-getfileinformationbyhandleex) |
| [ms-symlink] | [CreateSymbolicLinkW](https://learn.microsoft.com/en-us/windows/win32/api/winbase/nf-winbase-createsymboliclinkw) |
| [ms-streams] | [File streams](https://learn.microsoft.com/en-us/windows/win32/fileio/file-streams) |
| [ms-diskfree] | [GetDiskFreeSpaceExW](https://learn.microsoft.com/en-us/windows/win32/api/fileapi/nf-fileapi-getdiskfreespaceexw) |
| [ms-find] | [FindFirstFileW](https://learn.microsoft.com/en-us/windows/win32/api/fileapi/nf-fileapi-findfirstfilew) |
| [ms-final] | [GetFinalPathNameByHandleW](https://learn.microsoft.com/en-us/windows/win32/api/fileapi/nf-fileapi-getfinalpathnamebyhandlew) |
| [ms-filetime] | [SetFileTime](https://learn.microsoft.com/en-us/windows/win32/api/fileapi/nf-fileapi-setfiletime) |
| [ms-hardlink] | [CreateHardLinkW](https://learn.microsoft.com/en-us/windows/win32/api/winbase/nf-winbase-createhardlinkw) |
| [ms-profile] | [GetUserProfileDirectoryW](https://learn.microsoft.com/en-us/windows/win32/api/userenv/nf-userenv-getuserprofiledirectoryw) |
| [ms-getmode] | [GetConsoleMode](https://learn.microsoft.com/en-us/windows/console/getconsolemode) |
| [ms-lockfile] | [LockFileEx](https://learn.microsoft.com/en-us/windows/win32/api/fileapi/nf-fileapi-lockfileex) |
| [vs-community] | [Visual Studio Community 2026 terms](https://visualstudio.microsoft.com/wp-content/uploads/2026/07/Visual_Studio_2026-License-Community_ENU-2-1.docx) |

### Apple

| Tag | Source |
| --- | --- |
| [apple-abi] | [Writing ARM64 code for Apple platforms](https://developer.apple.com/documentation/xcode/writing-arm64-code-for-apple-platforms) |
| [apple-arch] | [Addressing architectural differences](https://developer.apple.com/documentation/apple-silicon/addressing-architectural-differences-in-your-macos-code) |
| [apple-jit] | [Porting just-in-time compilers](https://developer.apple.com/documentation/apple-silicon/porting-just-in-time-compilers-to-apple-silicon) |
| [apple-update] | [Updating Mac software](https://developer.apple.com/documentation/security/updating-mac-software) |
| [man], [man-open], [man-chmod], [man-rlimit], [man-suid] | [xnu man pages](https://github.com/apple-oss-distributions/xnu/tree/main/bsd/man/man2) |
| [man-mnt] | [getmntinfo(3)](https://github.com/apple-oss-distributions/Libc/blob/main/gen/FreeBSD/getmntinfo.3) |
| [pthread] | [libpthread, `src/pthread.c`](https://github.com/apple-oss-distributions/libpthread/blob/main/src/pthread.c) |
| [ld] | [ld-classic man page](https://github.com/apple-oss-distributions/ld64/blob/main/doc/man/man1/ld-classic.1) |
| [dyld] | [dyld man page](https://github.com/apple-oss-distributions/dyld/blob/main/doc/man/man1/dyld.1) |

### Java and others

| Tag | Source |
| --- | --- |
| [java] | [The java command, JDK 25](https://docs.oracle.com/en/java/javase/25/docs/specs/man/java.html) |
| [j-system], [j-file], [j-files], [j-path], [j-print], [j-lock], [j-charset] | [JDK 25 API](https://docs.oracle.com/en/java/javase/25/docs/api/java.base/module-summary.html): `System`, `File`, `Files`, `Path`, `PrintStream`, `BufferedWriter`, `FileLock`, `Charset` |
| [rust-win], [rust-gnu] | [windows-msvc](https://doc.rust-lang.org/rustc/platform-support/windows-msvc.html), [windows-gnu](https://doc.rust-lang.org/rustc/platform-support/windows-gnu.html) |
| [rust-san] | [Sanitizer targets](https://doc.rust-lang.org/unstable-book/compiler-flags/sanitizer.html) |
| [cldr] | [windowsZones.xml](https://github.com/unicode-org/cldr/blob/main/common/supplemental/windowsZones.xml) |
| [gh] | [GitHub-hosted runners](https://docs.github.com/en/actions/reference/runners/github-hosted-runners) |
| [gh-mac] | [Limits of arm64 macOS runners](https://github.com/github/docs/blob/main/data/reusables/actions/macos-runner-limitations.md) |
| [gh-image] | [Runner images](https://github.com/actions/runner-images) |
| [mise] | [mise GitHub backend](https://github.com/jdx/mise/blob/main/docs/dev-tools/backends/github.md) |

## 8. Not settled

| Question | How to settle it |
| --- | --- |
| Does the runtime compile far enough on Linux with `cargo clippy --target` for Windows? | Run it |
| Do Apple's and Microsoft's linkers accept Cranelift's objects? | #524, piece 5 |
| Can `--run` make code executable on a Mac without `MAP_JIT`? | #524 |
| Which JVM exit statuses, `os.name`, `java.io.tmpdir` and default stack size does Windows give? | Probe on a Windows JVM |
| Can a custom task switch keep the thread block's stack bounds right by documented means? | Research, or use fibers |
| Is there a byte-reproducible Microsoft link? | Link twice and compare |
| Can Windows programs be sandboxed for the corpus and `jtreg` tiers? | A separate survey |
| Which `ucal` function or table gives the zone name at run time? | Read ICU's documentation |
| The other claims marked **unchecked** | A Mac or a Windows machine, or further reading |
