# RuntimeClassLoading

This compiler cannot define or execute a new class from bytecode at run time.

Generate and compile the class before the native build. `ClassLoader.defineClass` needs run-time bytecode loading; use a JVM if the class is created after the build.

https://github.com/brolgac/brolga/blob/main/docs/decisions/0003-closed-world-declines.md
