# MissingDependency

The compiler reached a class outside the JDK that is absent from the class path. It may be an optional dependency of a library: the program reached the part that uses it.

Compare the build class path with the one used by `javac`. Supply the missing class or superclass from that dependency.

A class may be needed through a field, method, superclass or instruction, even when the source file has no import for it.

For example, `Widget.oldMethod()` needs the jar that supplies `Widget` when that class is missing from `-cp`.
