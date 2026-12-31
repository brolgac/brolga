# LeftOut

The parts of Java 25 this version leaves out. A missing JDK class or method in reachable code can block the build. A dependency missing from the class path normally produces a warning. See `brolgac --explain MissingDependency`.

The lists name areas, not every member. An area that is not listed can still lack a class or a method. Run `--check` again after a fix, which can reveal more. A replacement marked planned is not available yet.
