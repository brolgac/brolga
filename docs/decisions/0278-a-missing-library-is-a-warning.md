# 0278: A library missing from the class path is a warning, and the program throws when it needs it

- Status: adopted
- Date: 2026-12-31
- Issue: #110

## Decision

Many libraries contain code for other libraries that they can work with, such as three JSON libraries of which a program has one. Until now, brolgac refused to build such a program when that code could be reached. Now the build goes on, as a JVM would start the program.

- **The build warns once for each missing library.** `--check` and the JSON report list every place that uses one.
- **The program throws `NoClassDefFoundError` at the point where a JVM looks for the class**, with the same message and a `ClassNotFoundException` as its cause. A program can catch it. What a line does before that point still happens, and casting `null` to a missing class still works.
- **A project can ask for the old behaviour** with `missing-dependencies = "error"` under `[program]` in `brolga.toml`. The build then stops. There is no command line option for it.
- **Everything else that stopped a build still does:** a part of the JDK that brolga leaves out, a class file that can't be read, a method missing from a class that is there, and a main class that can't be loaded.

A class path doesn't say which jar a missing class belongs to. The warning groups classes by the start of their package name, such as `org.elm`, so it can join two libraries of one vendor or split one library in two.

## Measured

- `OptionalClasses` uses missing classes in every way the JVM specification lists: creating one, arrays of one, casts and type tests, fields, static and instance methods, lambdas, pattern and enum switches, `catch`, annotations and records. Its 74 lines are the same on OpenJDK 25 and in builds with and without optimization. `MissingCatchTypes` and `MissingOrder` do the same for inherited members, for interfaces with default methods, and for several classes missing at once.
- Three small complete programs give the same bytes as before, and their builds take 0.4% fewer instructions.

## What is given up

- **A forgotten jar shows up later.** Before, the build stopped. Now it warns, and the program fails when it first needs the jar. The setting is for projects that don't want that.
- **A JVM sometimes fails earlier.** Before it runs a class, a JVM checks that values fit the types they are passed as. For that it may have to load a missing class, although the code that uses it never runs. We found six such cases, for instance a method that throws its parameter of a missing exception class. There, OpenJDK throws when the class is first used, and a program built by brolga goes on. The status page lists this.
- **With two missing exception classes in different methods of one class, the error can name the other one.** The JVM throws the same error at the same point, and the specification doesn't say which class it names.
- **The error's stack trace is shorter**, because a compiled program has no class loader.

## What would reopen it

- Warnings that name the wrong library in real programs.
- A program that depends on the earlier failure.
