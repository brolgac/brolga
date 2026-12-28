# Calls to C and callbacks from C on Windows x64

`Calls.java` calls C through `java.lang.foreign` and has C call back: a function of the C
library, seven arguments of mixed kinds each way (so some go in registers and some on the
stack), 2000 callbacks with a collection among them, and callbacks nested six deep with a stack
trace taken at the bottom. `probe.c` is the C side.

The Linux JVM is the oracle: the same sources run there against `libprobe.so`.

```
gcc -shared -fPIC -O1 -o libprobe.so probe.c
x86_64-w64-mingw32-gcc -shared -O1 -o probe.dll probe.c
javac -d classes Calls.java
java --enable-native-access=ALL-UNNAMED -cp classes Calls ./libprobe.so > jvm.out
brolgac -cp classes --main Calls --target=x86_64-pc-windows-gnu \
    --runtime=target/x86_64-pc-windows-gnu/release/libbrolga_rt.a -o calls.exe
./calls.exe probe.dll | diff - jvm.out
```

## Result

2026-12-25, Windows 11 under WSL 2 interop, JDK 25.0.5, GCC 13 and GNU ld 2.41.90: the output
is the JVM's, also with `JRT_GC_STRESS=1`.

## Not covered

- A variadic C function that takes a `float` or `double`. Windows wants such an argument in
  both an integer and a float register, and nothing here arranges that.
- A library named by a Windows path with backslashes: `Path.of` does not take one as absolute.
- The default lookup searches `msvcrt.dll` alone.
- The report of a stop signal while C runs, which is Linux's alone.

## The x87 control word around a callback

`X87.java` and `x87.c`: C sets the x87 control word (24-bit precision, rounding toward zero and
three other values), calls back into Java, and reports the word after the callback. Java runs
`Math` functions, parses and formats a `double` inside the callback, after it, and after a call
that leaves the word changed. Build and run as above, with `x87.c` and `X87`.

2026-12-27, the same machine: the output is the Linux JVM's but for one line. The word C set is
the word the callback sees and the word C finds afterwards, a word left changed stays for the
task, and no result of Java's arithmetic or of the runtime's depends on it, since neither uses
the x87 unit. The one line: a thread started while the word is changed starts with the
program's first word, where the JVM's thread starts with the changed one. A build for Linux
prints the same line, so that is the runtime's on every system and not Windows's.
