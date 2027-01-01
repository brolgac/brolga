# VersionMismatch

The class is present, but the referenced field or method is missing. This stops the build even when missing dependencies are allowed.

Compare the missing member's name, type and parameters with the Java 25 API of any JDK superclass or interface. Then compare the jar on `-cp` with the version used to compile the program, and recompile against the supplied jar if needed.

If `Widget` extends `Thread`, `Widget.stop(int)` and a field named `Widget.stop` are different from `Thread.stop()`. Those members belong to the dependency; check which `Widget` jar javac used. If the exact member belongs to a JDK ancestor, check whether this library supplies it. The compiler cannot distinguish these cases from the class-path owner alone.

For example, a program compiled to call `Widget.oldMethod()` fails when the supplied `Widget` has only `newMethod()`.
