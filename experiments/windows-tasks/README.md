# A task on a stack another task left

A thread's stack is kept when the thread ends and given to the next one. On Windows the thread
information block's stack limit starts again near the top of such a stack, though an earlier
task used it further down. `Reuse.java` has a thread use little of a stack, the next recurse
1500 to 3000 frames with a collection and a caught exception at the bottom, a third throw from
2500 frames down, then a stack overflow that is caught, a deep thread after it, and eight deep
threads that are collected while they sleep.

The Linux JVM is the oracle.

```
javac -d classes Reuse.java
java -cp classes Reuse > jvm.out
brolgac -cp classes --main Reuse --target=x86_64-pc-windows-gnu \
    --runtime=target/x86_64-pc-windows-gnu/release/libbrolga_rt.a -o reuse.exe
./reuse.exe | diff - jvm.out
```

## Result

2026-12-27, Windows 11 under WSL 2 interop, JDK 25.0.5: the output is the JVM's, with the
optimizer on and with `--opt-java=off`, and with `JRT_GC_STRESS=1`.
