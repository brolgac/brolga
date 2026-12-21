# 0032: The default library folder keys on content; a JDK behind a launcher shim is not identified

- Status: adopted
- Date: 2026-12-06

## Decision

The default library folder is rebuilt when its stamp changes. The stamp holds the compiler binary's size and time, a hash of the JDK's identity with the environment variables `javac` reads, and a hash of every library source's name and bytes.

The JDK is identified without starting a JVM. When the `javac` on `PATH` resolves to `<home>/bin/javac` in a JDK, the identity is the home, its `release` file and its module image's size and time. Any other `javac` is a launcher shim, and the shim's resolved path and `JAVA_HOME` stand in for the JDK.

## Evidence

- Learning the JDK behind a shim means starting `javac`: 90 to 104 ms per call, release build, five runs, on a laptop with a `mise` shim. Hello compiles in about 350 ms.
- Through a real JDK path the identity needs a few `stat` calls and one small read, under 1 ms.
- Hello against a current default folder on the reference machine: +4.0 ms wall (322.8 to 326.8 ms, +1.2%), +17.4M user instructions (+0.65%), all of it reading and hashing 423 sources (2.3 MB). The shim and direct paths cost the same.
- A key from name, size and times alone would cost about 0.5 ms. It rebuilds the library after a fresh copy of unchanged sources, and a rebuild costs over two seconds. The content hash was kept.

## Given up

- A JDK switched by a version manager's own configuration, behind its shim and with `JAVA_HOME` unchanged, is not seen. The library stays built by the old JDK until the folder is removed or the compiler or a source changes. The library is built from the same sources either way. `--help` states the gap and the remedy under `-cp`.
- The compile-time budget passes the library as loose input, so it does not measure the +1.2%.
- Each hash is the first 8 bytes of a SHA-256. That detects change; it is no defence against a crafted collision, and nothing relies on it as one.

## What would reopen it

- A report of a stale library after a JDK switch.
- A way to learn the JDK behind a shim in a few milliseconds.
