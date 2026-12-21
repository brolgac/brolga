# 0111: A class file newer than Java 25 is refused, reached or not

- Status: adopted
- Date: 2026-12-12

## Decision

The compiler reads class files up to major version 69 (Java 25). A program class with a higher version is a `NewerClassFile` finding that names the class, its version, the newest release supported and the remedy (`javac --release 25`, or a jar built for that release). A build, `--run` and `--check` list every such class and stop. There is no option that lets one through.

Every class on the class path counts, including one the program never reaches. The supported maximum is one constant of ours, `MAX_CLASS_FILE_MAJOR`, and does not follow what the class-file parser can read.

Two things are not refused, as on JDK 25: a copy of a class under `META-INF/versions/N/` with `N` above 25 in a multi-release jar, and a `module-info.class`. Neither is ever loaded.

## Context

Issue 225. The parser reads versions 70 and 71 and rejects 72 and up, so a program built by `javac` 26 or 27 compiled without any check that its class files hold only what the compiler understands, and one built by `javac` 28 failed with a parser error that named nothing useful. Decision 0042 had recorded that gap as given up.

## Evidence

- `a_class_file_newer_than_java_25_is_refused` runs `java` 25 on the same class and requires the same words up to "this version of".
- `a_newer_class_file_is_refused` covers versions 70 (which the parser reads) and 99 (which it does not), two classes in one run, each mode.
- `newer_class_files_the_jvm_never_loads_are_ignored` builds a multi-release jar with a version 70 copy under `versions/26` and a version 99 `module-info.class`, and compares with the JVM. It was shown to fail when either was made to count.
- `a_java_8_class_file_builds` keeps older versions working.
- The tests rewrite the version of `javac` 25 output. No class file from a real later `javac` was tried.

## What is given up

- **A program that carries a too-new class it never uses.** The JVM runs it; the compiler refuses it. The compiler puts every class on the class path into its hierarchy before it knows what is reached, and it cannot read a version 72 class at all. Preview and unreadable classes are refused the same way. The way in is to rebuild the class for release 25 or take it off the class path.
- **An override.** A class file from a later release may hold constructs the compiler has no meaning for, and a wrong answer is worse than a refusal.
- A loose input file that declares a `java/` or `jdk/internal/brolga/` name is let through, because some callers pass the library's own files beside the program's, and the local `javac` sets their version (issue 233).

## What would reopen it

- Moving the target to a later release (decision 0042): the constant moves, in one place.
- A real program blocked by an unreached too-new class that cannot be rebuilt or removed. Skipping unreached classes needs the class hierarchy to be built from reached classes only, which is a larger change.
