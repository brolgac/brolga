# Instrumentation

This compiler does not support Java agents or `java.lang.instrument`.

There is no run-time class redefinition here. Transform classes before the native build, or run the agent on a JVM.

https://github.com/brolgac/brolga/blob/main/docs/decisions/0003-closed-world-declines.md
