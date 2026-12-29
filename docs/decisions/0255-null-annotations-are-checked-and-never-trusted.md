# 0255: null annotations are checked in the project's own code, and never trusted

- Status: adopted
- Date: 2026-12-28
- Issue: #41

## Decision

brolgac reads the JSpecify annotations `@NullMarked`, `@NullUnmarked`, `@Nullable` and `@NonNull` from class files. In a project's own marked code, a value that may be null and is used as if it couldn't be stops the build.

- **The mark is the switch, and an error is the default.** `@NullMarked` on the project's code turns the check on. The project file can turn the errors into warnings or switch the check off, for code that carries marks nobody checked before. The error message names the setting. The command line has none, because it would decide whether a program builds (principle 1).
- **Only the project's own packages are judged.** A library's marks say what its methods take and return, and the project's code is checked against them. The library's own code isn't judged.
- **Rules over one method at a time decide, before the optimizer.** So no build setting changes a verdict (principle 1). A value is non-null when it was created, tested or declared so on every path to its use.
- **A test of a field counts until the next call.** For a `final` field it counts for good. For any other field it ends at the next call, at a write to that field, at the start of a `synchronized` or `catch` block, and at the first use of a class, because each of these can run code that sets the field to null. A superclass of the method's own class is in use already, so using it ends nothing, unless its static initializer calls a method or touches another class's static field. The end of a `synchronized` block doesn't end it: brolga doesn't switch to another thread there. The owner agreed to this on 2026-12-28. A first version counted tests of local variables only, and in libraries most of its findings were in safe code.
- **Very large methods aren't checked:** those with more than 4,096 bytecode instructions or 128 local variable slots. The check compares all values of a method with each other, and a generated method with 2,000 fields took it 60 seconds.
- **`--check` counts nothing.** It lists only what would stop a build.
- **Code without the mark is left alone.** Its values are neither refused nor believed, and they fail at run time as on a JVM.
- **The optimizer never relies on an annotation** (0016, 0035). It may use only what is proven.
- **A mark on a module has no effect,** as JSpecify describes it for the class path. `module-info.class` stays ignored (0111).
- **A project setting may add a check at run time**, off by default: a marked parameter that receives null throws what `Objects.requireNonNull(argument, "argument")` throws. A JVM ignores the annotation, so such a program can stop here and run on there. The owner accepted this exception to principle 11 on 2026-12-28, because only somebody who asks for the check gets it. The status page lists the difference once the setting exists.

## Evidence

A prototype judged four annotated libraries (caffeine, guava, jsoup, spring-beans). Each is refused under every variant of the rules, with 253 to 626 findings, and a user can't repair them. Hence only the project's own code.

The rules were tried on 19 published libraries, each treated as if it were the project. They were not run. Of the findings, 60 in Guava and 60 in jsoup were read by hand, chosen by a fixed rule:

| | Guava 33.8.0 | jsoup 1.24.1 |
| --- | ---: | ---: |
| Findings while a field's test didn't count | 270 | 288 |
| Findings now | 134 | 198 |
| Of the 60 read: in safe code | 36 | 23 |
| Of the 60 read: right | 0 | 2 |
| Of the 60 read: can't be told from the method alone | 24 | 35 |
| Still reported now: in safe code | 8 | 8 |
| Still reported now: right | 0 | 2 |
| Still reported now: can't be told | 20 | 31 |

"Can't be told" means that it depends on how the class is used, such as on the order of calls or on what a collection holds. The eight of these that went away were read again, and each was safe.

In all 19 libraries together, 2,131 findings became 1,476. Of the ones that went away, 40 were read, and each was safe code.

Two generators test the rules. One makes safe programs, and 3,000 of them have to be accepted. The other makes programs with a mistake in them: whatever the check accepts runs on the JVM and may not throw a `NullPointerException`. Fifteen mistakes planted in the first version of these rules, and seventeen planted in a later one, were each noticed by one of the two.

As an optimization the annotations are worth little: in five programs, 89 to 98% of the null checks that are left are in library code. The reason for the feature is safety.

## What is given up

- Nulls from unmarked code, array elements, library methods without an entry in the list, and inferred generic types aren't noticed.
- Some safe code is refused, such as a queue polled after `isEmpty()`, or a record whose constructor replaces a null. In the samples above, that's certain for 8 of 28 findings in Guava and for 8 of 41 in jsoup.
- Nothing is reported in a very large method.

## What would reopen it

- Real annotated applications in which most findings are in safe code: then a warning could be the better default.
- Users who report mostly findings in safe code: then the most common pattern gets a rule.
- A random-program test that can't notice planted mistakes in the check. Then the rules have nothing that keeps them right.
