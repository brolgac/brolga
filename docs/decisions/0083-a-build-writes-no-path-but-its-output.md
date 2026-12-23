# 0083: A build writes no path but its output; the object file is held in memory

- Status: adopted
- Date: 2026-12-10

## Decision

`brolgac -o <output>` writes, truncates and removes nothing on disk except `<output>` itself (issue 124). The intermediate object file is an anonymous file in memory (`memfd_create`, close-on-exec), which `cc` opens as `/proc/<pid>/fd/<n>`. Before anything is written through that path, the compiler checks that the path leads to its own file (device and inode). Where `/proc` is missing, is not the kernel's, or does not show the compiler to `cc`, the build fails with a message. There is no fallback to a file on disk.

Any later intermediate (a response file, an archive, a second object) follows the same rule: in memory, or inside a folder the build created exclusively.

## Evidence

- Before, the object went to `output.with_extension("o")` and was deleted after the link: `-o app` destroyed a user's `app.o`, `-o server.v2` destroyed `server.o`, `-o own.o` deleted its own output, a symlink named `*.o` had its target overwritten, and two builds differing only in extension collided.
- Four tests cover a user's `.o` file, symlink and directory, a failed link, two builds at once, and `SIGINT`, `SIGTERM` and `SIGKILL` during the link. Each fails on the old code.
- Output bytes are identical to the old path's for two programs. Compiler peak memory on the gateway: 138,688 KiB before, 138,624 after (median of 5).
- One adversarial review found no remaining write or removal beside an output. Its experiment with a `/proc` that was not procfs overwrote a chosen file; with the identity check the build refuses and the file is untouched.
- Built with gcc and GNU ld, and with clang 21; the reviewer also linked through lld and ccache.

## What is given up

- A build needs `/proc`, and a `cc` that can read the compiler's process. A compiler binary that is not readable, is setuid or setgid, or has file capabilities cannot build; the message says so.
- `gold`, `mold` and `distcc` were not tried.
- A failed link still removes the previous output, and two links into one output at once still race (issue 130).

## What would reopen it

A supported platform without `/proc` or `memfd_create`, or a linker that cannot read its input from such a path. The replacement is a folder created exclusively and removed on every exit, never a name beside the output.

## Amended 2026-12-11: the link's output is staged, then renamed into place (issue 130)

The rule now reads: a build writes, truncates and removes nothing the user named or owns except `<output>`, and it creates two things of its own, each under a name made exclusively.

- A folder `brolgac-link-XXXXXX` under the temp folder (an empty `TMPDIR` means `/tmp`), mode 0700 whatever the umask, where `cc` writes the executable.
- A file `.brolgac-XXXXXX` beside the output, created with `O_EXCL`, which receives a copy of the executable and is renamed over the output. A rename is atomic only within one file system, so this name has to be beside the output. This replaces "never a name beside the output" in the last section.

The output is replaced only after `cc` exits with success. A failed or killed build leaves the previous output as it was: same inode, bytes, mode and modification time.

### Evidence

- One adversarial review in two passes (`reports/failed-link-keeps-output-review-opus.md`). The first pass showed that a writer of the output's folder could swap the reserved name for a symlink and have the executable written into another file (3 of 3 builds), and that the device branch could write over the start of a regular file. Both are closed: the copy goes through `/proc/<pid>/fd/<n>` of a descriptor held from creation, the name is compared with that descriptor by device and inode before the rename, and a device or pipe is opened once with `O_PATH` and written through that descriptor. The second pass swapped the name for a symlink, another file and a hard link, with and without putting it back, and no byte landed outside the held file.
- `cp` does the copy because a write descriptor in this process can be inherited by a child that another thread forks, and running the new executable then fails with `ETXTBSY`. A test installs and runs 800 executables on 8 threads; it failed within three rounds with an in-process copy.
- Tests in `differential.rs` and `output.rs` cover a failed link over a file and over a symlink, `SIGINT`, `SIGTERM` and `SIGKILL` during the link, two builds into one output (fails 12 of 12 on the old code), both swaps by construction, and a umask without the owner's write bit.

### What is given up

- A build killed during the link leaves its staging folder under the temp folder, about 7.5 MB for a small program. No signal handler removes it.
- A build killed during the copy leaves `.brolgac-XXXXXX` beside the output.
- Between the identity check and the rename, a writer of the output's folder can still put their own file under the reserved name and have it renamed over the output. Such a writer can replace the output directly.
- A symlink to an empty or missing file is replaced, where GNU ld writes through it. A socket at the output fails the build, as `cc` does.
- Not tried: file systems that refuse a mode change (vfat, some FUSE mounts), where the build would fail with the output unchanged.

### What would reopen it

A linker that can write its output through a descriptor, which would remove the staging folder, or a report of leftover staging folders filling a temp folder.


## Amended 2026-12-21: macOS hands the object over in a private file (issue 523)

Linux is unchanged. macOS has no `memfd_create` and no `/proc`, so there the object file is `object.o` in a folder `brolgac-link-XXXXXX` that the build makes under the temporary folder, with mode 0700 for the folder and 0600 for the file, whatever the umask. The build removes both when it ends, whether it succeeds or not. A shell in a process group of its own waits for the compiler to end and then removes the file and the folder, so a build ended by a signal leaves nothing, `SIGKILL` included. The shell gets no environment, because a variable such as `TMOUT` would end its wait early, and it holds the folder it was started in, so it never deletes in another one.

### What is given up on macOS

- The object has a name on disk while the link runs. The same user can read or replace it, as they can the linker's staged output.
- A power failure, or a signal that ends the shell and the compiler together, leaves the folder.
- Mode 0700 keeps nobody out when the temporary folder is shared and not sticky, or on a volume that ignores ownership. The folder takes no access control entries from the temporary folder (issue 541). An entry on the temporary folder itself can still let its holder rename the private folder away. The default temporary folder belongs to the user alone.
- A build needs `/bin/sh`, `/bin/rm` and `/bin/rmdir`, and starts one more process.

### What would reopen it

Apple's linker reading an object from `/dev/fd/N` of a file that has no name. Not tried.
