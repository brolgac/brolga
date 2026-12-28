# Copies, junctions and emptied files on Windows

Three programs to run against a JVM on Windows. Both take the JDK's `java.exe` as the oracle, as
the behaviour is Windows's own.

`Copies.java` copies a read-only file with and without `COPY_ATTRIBUTES`, copies a folder with
it, and asks whether a folder's stream is a `SecureDirectoryStream`.

`Junction.java` takes a folder that holds `real\kept.txt`, `tree\a.txt` and a junction
`tree\link` to `real`, made with `mklink /J tree\link real`. It asks what the junction is,
walks `tree`, then deletes the tree as a recursive delete does.

`Truncated.java` takes a folder that holds `a.txt` to `e.txt` and opens them in the ways that
empty a file: `Files.writeString`, `FileOutputStream`, `TRUNCATE_EXISTING` alone, with `CREATE`
and `NOFOLLOW_LINKS`, and `APPEND` beside them. It is run four times: over plain files, and over
files that `attrib` made hidden (`+h`), system (`+s`) and read-only (`+r`).

```
javac --release 21 -d classes Copies.java Junction.java Truncated.java
brolgac -cp classes --main Copies --target=x86_64-pc-windows-gnu \
    --runtime=target/x86_64-pc-windows-gnu/release/libbrolga_rt.a -o copies.exe
```

## Result

2026-12-27, Windows 11 under WSL 2 interop, against JDK 21.0.9 on Windows.

`Copies`: the same lines, but for the time of the copied folder. A JVM on Windows leaves a
copied folder the time of its making, and a program built here gives it the source's, as on
Linux.

`Junction`: the same lines, but for `isOther`. Both take the junction as a folder and not as a
symbolic link, both walk through it, and in both the delete of the tree deletes `kept.txt`
behind it. `BasicFileAttributes.isOther` is true on the JVM and false here.

`Truncated`: of 36 lines, the same but for two kinds. `FileOutputStream` over a hidden or a
system file fails on the JVM and writes here; the JVM's `Files.writeString` and
`Files.newOutputStream` write over both, as here. `TRUNCATE_EXISTING` on a folder is an
`AccessDeniedException` on the JVM and a `FileSystemException` here. A read-only file is refused
by every one of them on both, and keeps its text.

## Not covered

- `O_NOFOLLOW` with a truncating open of a symbolic link, which must leave the link's target as
  it was.

- Symbolic links, which this machine may not make. The workflow's Windows machine runs the
  fixtures that make them.
- A folder that cannot be read to its end, for the error `readdir` reports.
