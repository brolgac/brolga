# Copies and junctions on Windows

Two programs to run against a JVM on Windows. Both take the JDK's `java.exe` as the oracle, as
the behaviour is Windows's own.

`Copies.java` copies a read-only file with and without `COPY_ATTRIBUTES`, copies a folder with
it, and asks whether a folder's stream is a `SecureDirectoryStream`.

`Junction.java` takes a folder that holds `real\kept.txt`, `tree\a.txt` and a junction
`tree\link` to `real`, made with `mklink /J tree\link real`. It asks what the junction is,
walks `tree`, then deletes the tree as a recursive delete does.

```
javac --release 21 -d classes Copies.java Junction.java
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

## Not covered

- Symbolic links, which this machine may not make. The workflow's Windows machine runs the
  fixtures that make them.
- A folder that cannot be read to its end, for the error `readdir` reports.
