# 0084: A failed replacing copy or move keeps the existing target, where the JVM loses it

- Status: adopted. Superseded by [0146](0146-cross-device-moves-pin-the-source-and-name-recovery-paths.md) for signals during a set-aside, a source that changes during a cross-device move, and cross-device recovery limits; the rest stands.
- Date: 2026-12-10

## Decision

`Files.copy` and `Files.move` with `REPLACE_EXISTING` leave the existing target untouched when they throw (issue 122). The JVM deletes the target first and can lose it. On success, and in which exception each failing case throws, behaviour equals the JVM's, with the exceptions listed below.

- Same file system: one `rename` over the target.
- A copy, or a move across file systems: the new content is written to a name created exclusively in the target's folder and renamed over the target. The old target is removed only after its replacement is in place, and every failure before that is undone.
- Where a file must replace a folder or the reverse, the old target is renamed aside and restored on failure. Undo renames refuse to overwrite; a second failure is attached to the first exception and names the temporary path.
- Creation is always one call that fails on an existing name. Temporary files are mode 0600 and folders 0700 from the creating call.
- `COPY_ATTRIBUTES` follows the JVM's system calls and order. The copy holds no content until it is restricted to its owner, and its final mode never exceeds the source's.

## Evidence

- The API documentation does not promise that the target is gone after a failed replacement; the difference shows only after an exception.
- 26 calls where the JVM's tree changes after the exception and ours does not, each a test requiring the same inode, owner, group, mode and modification time afterwards (`crates/brolgac/tests/file_trees`). With the earlier removal-first code put back, exactly the affected tests fail.
- Over a thousand copy and move calls compare stdout and the whole resulting tree with the JVM's, under three umasks for `COPY_ATTRIBUTES`.
- JVM behaviour was settled by probes and `strace` of the JVM's system calls. No OpenJDK source was read.
- Two passes of one adversarial review; its findings are fixed except those listed under "given up".

## Differences from the JVM, all deliberate

| Case | JVM | Here |
| --- | --- | --- |
| Failed `REPLACE_EXISTING` copy or move (26 probed cases) | target deleted or overwritten | target as it was |
| Copy of another user's empty set-uid file with `COPY_ATTRIBUTES` | keeps set-uid | drops it |
| Cross-device move onto an unlistable non-empty folder, when the source also cannot be read or removed | `DirectoryNotEmptyException` | the source's error |
| Source path through an unlistable non-empty target with `..` | `DirectoryNotEmptyException` | `NoSuchFileException` |
| `walk` | holds descriptors while walking | holds none |
| A `lines` stream stopped early and never closed | closed eventually by the collector | holds its descriptor for the life of the program |

Kept as on the JVM although it destroys data on success: `move(linkToF, f, REPLACE_EXISTING)` leaves `f` a link to itself. So is the loss of a read-only file's extended attributes under `COPY_ATTRIBUTES`.

## What is given up

- A replacement needs room for the old and new file at once. On a nearly full disk the JVM can succeed where this fails. Not tested.
- A process killed inside a set-aside leaves the old target whole under a `.brolga-tmp-` name; killed after a cross-device copy, it leaves the source under one with the complete copy at the target.
- A signal inside those windows, a source replaced by another process during a cross-device move (issue 132), and undo renames on file systems without `RENAME_NOREPLACE`, where the fallback is a plain `rename` as the JVM always uses.
- One case needs no race: replacing one's own unlistable non-empty folder inside another user's sticky folder with a third user's file can leave the folder under a temporary name. Nothing is lost and the exception says where it is.
- Not verified: running as root, sticky folders such as `/tmp`, FIFOs and sockets, a full disk. `Files.find`, `walkFileTree` and `FileTime`'s `TimeUnit` methods are build-time findings.

## What would reopen it

A program that depends on the target being absent after a failed replacement, or documentation that comes to promise it. Keeping extended attributes of read-only files is a small change if a user needs it.
