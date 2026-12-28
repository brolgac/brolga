# 0255: null annotations are checked in the project's own code, and never trusted

- Status: adopted
- Date: 2026-12-28
- Issue: #41

## Decision

brolgac reads the JSpecify annotations `@NullMarked`, `@NullUnmarked`, `@Nullable` and `@NonNull` from class files. In a project's own marked code, a value that may be null and is used as if it couldn't be stops the build.

- **The mark is the switch, and an error is the default.** `@NullMarked` on the project's code turns the check on. The project file can turn the errors into warnings or switch the check off, for code that carries marks nobody checked before. The error message names the setting. The command line has none, because it would decide whether a program builds (principle 1).
- **Only the project's own packages are judged.** A library's marks say what its methods take and return, and the project's code is checked against them. The library's own code isn't judged.
- **Rules over one method at a time decide, before the optimizer.** So no build setting changes a verdict (principle 1). A value is non-null when it was created, tested or declared so on every path to its use.
- **At first a test counts for locals and parameters only.** A test of a field doesn't count, because another thread may change the field before its next read. Rules may become more lenient later. They don't become stricter for a program that builds.
- **Code without the mark is left alone.** Its values are neither refused nor believed, and they fail at run time as on a JVM.
- **The optimizer never relies on an annotation** (0016, 0035). It may use only what is proven.
- **A mark on a module has no effect,** as JSpecify describes it for the class path. `module-info.class` stays ignored (0111).
- **A project setting may add a check at run time**, off by default: a marked parameter that receives null throws what `Objects.requireNonNull(argument, "argument")` throws. A JVM ignores the annotation, so such a program can stop here and run on there. The owner accepted this exception to principle 11 on 2026-12-28, because only somebody who asks for the check gets it. The status page lists the difference once the setting exists.

## Evidence

A prototype judged four annotated libraries (caffeine, guava, jsoup, spring-beans). Each is refused under every variant of the rules, with 253 to 626 findings, and a user can't repair them. Hence only the project's own code.

Letting a test of a field count would remove 37 to 58% of the findings in three of them.

As an optimization the annotations are worth little: in five programs, 89 to 98% of the null checks that are left are in library code. The reason for the feature is safety.

## What is given up

- Nulls from unmarked code, array elements, library methods without an entry in the list, and inferred generic types aren't noticed.
- Some safe code is refused, such as a queue polled after `isEmpty()`. Of 25 findings in libraries that were read by hand, 18 were of this kind.

## What would reopen it

- Real annotated applications in which most findings are in safe code: then a warning could be the better default.
- Users who report mostly findings in safe code: then the most common pattern gets a rule.
- A random-program test that can't notice planted mistakes in the check. Then the rules have nothing that keeps them right.
