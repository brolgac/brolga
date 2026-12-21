# RuntimeBytecode

This compiler cannot execute classes generated after the build.

Generate the classes before compiling the program, then compile them with the program. If the generated class depends on run-time data, use a JVM.

https://github.com/brolgac/brolga/blob/main/docs/decisions/0003-closed-world-declines.md
