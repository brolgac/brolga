# 0255: null annotations are checked in the project's own code, and never trusted

- Status: adopted
- Date: 2026-12-28
- Issue: #41

## Decision

brolgac reads the JSpecify annotations `@NullMarked`, `@NullUnmarked`, `@Nullable` and `@NonNull` from class files. In a project's own marked code, it reports a value that may be null and is used as if it couldn't be.

- **The check is off by default.** `level = "warn"` or `level = "error"` in the project file turns it on for the project's code marked `@NullMarked`. Warnings let the build go on, and it prints the first ten and how many more there are. Errors stop it. The command line has no setting for it, because it would decide whether a program builds (principle 1).
- **Only the project's own packages are judged.** A library's marks say what its methods take and return, and the project's code is checked against them. The library's own code isn't judged.
- **Rules over one method at a time decide, before the optimizer.** So no build setting changes a verdict (principle 1). A value is non-null when it was created, tested or declared so on every path to its use.
- **A test of a field counts until something may set the field to null.** For a `final` field it counts for good, and also for one that nothing in the program sets to null. Without a `main` that second rule holds only for `private` fields whose nest is given completely. For any other field it ends:
  - at a write that may store null, and at the start of a `synchronized` or `catch` block. It doesn't end where a `synchronized` block ends, because brolga doesn't switch to another thread there.
  - at a call, or the first use of a class, that may set the field to null. brolgac sees the whole program, so it looks up what everything reachable from there stores. A call into C, one of which nothing is known, and one that can write more than 256 fields count as setting every field to null.
  - with threads, also at a call that lets another thread run or can show what another thread wrote, if code of another thread may set that field to null. Such calls are those that wait or take a lock, `volatile` accesses, everything in `java.util.concurrent`, a `VarHandle` in any mode but `get` and `set`, and `Thread` methods such as `isAlive` and `isInterrupted`. A `volatile` field also loses its test when the method reads another `volatile` field.
  - A field that another thread writes without synchronization may keep its test.
- **Two more ways to read a field count like the field itself.** One is a method that only returns a `final` field and can't be overridden, such as a record's accessor. The other is a field that was just given what a library method returned, which is treated like a local variable with the same value.
- **A collection's answer counts.** After `containsKey` or `putIfAbsent`, and in a walk over `keySet()`, `get` with the same key gives a value. So do `peek` and `poll` after `isEmpty()` said no. This holds for a library collection in a field whose declared contents can't be null, until a call that can change any collection. It relies on keys and comparators that behave as their documentation asks and that do not change the map.
- **Without a `main`, the given classes are taken to be the whole program.** A call that nothing in them implements counts as writing every field. Inside library code this is so only for types that the checked classes take as a parameter or keep in a field.
- **Very large methods aren't checked:** those with more than 4,096 bytecode instructions or 128 local variable slots. The check compares all values of a method with each other, and a generated method with 2,000 fields took it 60 seconds.
- **`--check` counts nothing.** It lists each report with its place.
- **Code without the mark is left alone.** Its values are neither refused nor believed, and they fail at run time as on a JVM.
- **The optimizer never relies on an annotation** (0016, 0035). It may use only what is proven.
- **A mark on a module counts** for the classes of the same folder or jar. `module-info.class` has no other effect (0111).
- **`Nullable` counts from any library,** told by its simple name. The marks and `NonNull` are JSpecify's only.
- **Nothing is reported in code annotated `Generated`,** by that simple name, because nobody edits it by hand.
- **An `assert` is taken to be on.** Guava's `Preconditions.checkNotNull` and `Verify.verifyNotNull` are tests, told by their names.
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
- Some safe code is refused, such as a walk over `keySet()` that prints each value, or a record whose constructor replaces a null. In the samples above, that's certain for 8 of 28 findings in Guava and for 8 of 41 in jsoup.
- Nothing is reported in a very large method.

## What would reopen it

- A sample from real annotated applications in which at most a third of the findings are in safe code: then the check runs by default.
- Users who report mostly findings in safe code: then the most common pattern gets a rule.
- A random-program test that can't notice planted mistakes in the check. Then the rules have nothing that keeps them right.

## Amendment (2026-12-29): everyday Java is accepted

The first version ended every field's test at the next call, and knew no collections. The rules above are the new ones (#1115). The numbers under "Evidence" are from the first version.

| | Before | Now |
| --- | ---: | ---: |
| Everyday patterns refused, of 53 in `NullIdioms.java` | 21 | 6 |
| Findings in Guava 33.8.0 | 134 | 107 |
| Findings in jsoup 1.24.1 | 198 | 170 |
| `--check` of Guava without a `main` | 7.7 s | 9.5 s |
| `--check` of jsoup without a `main` | 3.6 s | 4.9 s |

- **Which stores can't store null** is read off a first pass, in which every store counts as one that may. A second pass then uses what the first has proven. A value counts as non-null where the check knows it, where checked code declares it, and where it is `new`, an array or a constant.
- **Given up:** a declaration is believed also where Java leaves a field or an array element null for a while. A method that the constructor calls too early can read such a null, and the check doesn't report it.
- **Of the six patterns still refused,** four use a value that really can be null.
- **The time** goes mostly into a second pass over the program, which is needed only without a `main`.
- **The tests** are 3,000 generated safe programs, the generated programs with a mistake, and programs written for each way two reviews found to get a null past the check. Of 56 mistakes planted in the rules, 52 are noticed. The other four remove one of two checks that cover each other.

## Amendment (2026-12-30): off by default, and four more things accepted

The first condition under "What would reopen it" was met (#1171). Seven published applications that use `@NullMarked` were checked. Of their reports, 174 chosen at random were read one by one. The shares below weigh each application by its number of reports.

| | Before | Now |
| --- | ---: | ---: |
| Reports in the seven applications | 1,260 | 688 |
| Of the reports read: in safe code | | 74% |
| Of the reports read: right | | 15% |
| Of the reports read: can't be told from the code read | | 10% |

- **So most reports are still in safe code, and the check is off by default.** It runs by default once at most a third of the reports in such a sample are in safe code. @nanodeath set that limit. One reason is that a single report can't be silenced: the smallest part of a program that can be left out is a method, with `@NullUnmarked`.
- **None of the 22 reports that were right went away.** The 24 of the sample that did were all in safe code.
- **The most common patterns left** are two conditions that depend on each other, a getter called twice (#1172), a field read after a call, and a walk over `keySet()`.
- **Given up:** a program that the check accepts can throw a `NullPointerException` where an `assert` is wrong, in generated code, or where a class of Guava's name isn't Guava's.
- **Cost:** `--check` of Guava 33.8.0 without a `main` takes 0.34% more instructions.
- **What would reopen it:** reports from users of a null that an `assert` or generated code let through.

## Amendment (2026-12-30): a getter counts like the field it returns

A program often tests a getter and then calls it again. The check used to report the second call (#1172).

- **What counts as a getter:** an instance method without parameters that only returns a field of its object. The field may change later, but it isn't `volatile`. Every method that the call can reach must be such a getter. A `synchronized` method, one that computes something, and one called through a bridge method don't count.
- **When the test ends:** at the same places as a test of the field itself. If the call can reach getters of different fields, a store that may set any of them to null ends it. In a chain such as `a.b().c()`, a new value for `b` ends the test of `c`, even if the new value isn't null.
- **In a constructor,** an assignment ends the test of a `final` field too.
- **A limit of 16 fields.** A call that can reach getters of more fields than that gives a new value each time, so the check stays fast.
- **Without a `main`,** the check sees only the overriding methods in the given classes.

On the seven applications, 688 reports became 629. The 59 that went away were read one by one, and each was safe code.
