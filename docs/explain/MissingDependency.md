# MissingDependency

A class outside the JDK is missing from the class path. Compare `-cp` with the class path you gave `javac`. Add the jar or folder that supplies the class and rebuild.

By default the build warns once per leading package. Run `brolgac -cp classes --main App --check` to see each reachable use, or add `--format=json` to the build. A library may use the class only for an optional feature. If the program needs the class, it throws `NoClassDefFoundError` at that point. Code that can only run after that point is not checked for null. A missing superclass or interface can prevent a class from loading. A missing catch type can prevent even unrelated methods of its class from running.

For example, `Widget.oldMethod()` needs the jar that supplies `Widget` when that class is missing from `-cp`.

If the jar contains `Widget` but lacks `oldMethod()`, the build stops with `VersionMismatch`.

To stop the build for a missing dependency, set `missing-dependencies = "error"` under `[program]` in `brolga.toml`. An absent entry point, an unusable class file or a missing part of the JDK still stops the build.
