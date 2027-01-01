# 0154: Reflective access to members is not planned; a two-part test draws the line

- Status: adopted by the owner on 2026-12-18; superseded in part by 0156 (`Class.forName` of a constant, the wording of part 1, the atomic field updaters) and by 0282 (annotations of a class)
- Date: 2026-12-18
- Supersedes: the reflection clause of 0003, and the `Annotation` and `java.lang.reflect` lines of 0153's deferred table

## Decision

A reflective feature is not planned when both parts of this test hold.

1. **It defeats the optimizer.** Code that uses the feature cannot be brought near the speed or size of the direct form of the same operation, because the feature hides from the compiler what the direct form shows it: the method called, the field read or written, the class constructed. No analysis that keeps compile time near linear (principle 2) recovers that.
2. **A build-time form exists.** The same result can be had from code generated before or during the build, which uses the direct form and runs on a JVM as well (principle 11).

A feature that fails part 1 costs nothing to support and is supported. A feature that passes part 1 and fails part 2 is not settled by this record and gets its own.

The test gives these answers.

| Feature | Part 1 | Part 2 | Answer |
| --- | --- | --- | --- |
| `Method.invoke`, `Constructor.newInstance`, `Class.newInstance` | Holds. The target is a run-time value, so the call cannot be devirtualized or inlined, its arguments are boxed into an array, and every method that could be the target must stay in the binary | Holds: a generated class calls the method directly | Not planned |
| `Field.get`, `Field.set` and their typed forms | Holds. A write the compiler cannot attribute to a field ends every fact proven from "all writes are visible": nullness, never written again, scalar replacement of the holder | Holds: generated accessors | Not planned |
| Listing or finding members: `getMethod`, `getMethods`, `getField`, `getDeclaredFields`, `getConstructor`, `getRecordComponents` and the rest of that family | Holds. The members of every class that could be asked must be kept with their names and descriptors, so unreachable members can no longer be removed, and a program that finds a member goes on to use it | Holds: the generator reads the members at build time | Not planned |
| Annotations read at run time: `getAnnotation`, `getAnnotations`, `isAnnotationPresent` | Holds for an annotation on a member, which is reached only through a `Method`, `Field` or `Constructor`. Holds weakly for one on a class: the read hides no call, but a marker interface or a constant gives the optimizer a type fact where the read gives it a table lookup | Holds: an annotation processor reads them at build time | Not planned |
| Reflection configuration files that list the members to keep | Part 1 still holds for each listed member; the list only bounds how many | Holds | Not planned |
| What a `Class` answers from type metadata: `getName`, `getSimpleName`, `isInstance`, `cast`, `isAssignableFrom`, `isArray`, `isInterface`, `getModifiers`, component types, enum constants | Fails. The runtime already holds this for casts and `instanceof`, and a program that never asks carries no name data | | Supported (status row "`Class` objects") |
| `Class.forName` of a string constant | Fails. The compiler replaces it with the class literal | | Planned (issue 104) |
| `java.lang.reflect.Array` and `java.lang.reflect.Modifier` | Fails. An array of a class known only at run time is built from the same type metadata, and `Modifier` is arithmetic on an `int` | | Planned with the library |

The kind of never is "use this instead": generate the code at build time.

This record replaces one clause of decision 0003, "reflection for members known at compile time or listed in configuration", which had left the question open. The rest of 0003 stands.

It also changes two lines of decision 0153's "Deferred past 0.1" table, which says each area there can be added without a new decision. `Annotation` and the members whose signatures name a `java.lang.reflect` type other than `Array` and `Modifier` are not planned. The 0.1 bar that 0153 sets is unchanged, because both kinds of row are outside it.

## Context

Decision 0003 put reflection under "decided later, not refused", and decision 0060 kept it out of 0.1. The status row read `missing`, size XL, with the note that it needs per-program metadata as GraalVM Native Image has. That described a plan nobody had agreed to.

The owner settled it on 2026-12-18. General reflection is out of scope. "Cheap" reflection, such as looking up a class's name, is fine. The expensive kind, such as dispatching a method, is not. His statement of the boundary: these are features that resist, or make impossible, the optimizations the non-reflective paths normally get; ordinary method dispatch exists, reflective dispatch cannot in practice be optimized to nearly the same level, and an alternative exists in types generated at build time.

The direction in `PROGRESS.md` already said that parts of Java that cannot be made fast are left out on purpose, each with its replacement, and that programs which wire themselves by reflection belong on a JVM.

## Evidence

The decision rests on reasoning from the design and on the owner's statement. Nothing was built or measured for it.

- The optimizer's facts come from seeing every call and every field write (principle 4). Field nullness is one gathering run over all writes, and a runtime function that writes a Java field has to be listed by name for those facts to stay true (decision 0035). `Field.set` is a write with no such listing possible.
- Methods no call reaches are removed and leave only a short entry (decision 0031), and class metadata is built only for classes a program uses (decision 0027). Finding a member by a computed name makes every member of every candidate class reachable.
- Demand, from `tests/status/demand-coverage.md` as measured at `04573ec7d285` over 40 libraries: `Method.invoke` has 185 call sites in 28 libraries, `Class.getMethod` 148 in 25, `Constructor.newInstance` 101 in 24, `Field.get` 56 in 19. The demand is wide, so the cost of declining is real.
- Annotation reads, from the per-library check reports of the same measurement: 8 of the 40 libraries read an annotation from a `Class` (21 call sites), against 136 call sites that read one from a method, field or constructor. All 8 also call `Method.invoke`, `Constructor.newInstance` or `Field.get` and `set`, and 7 of the 8 also read annotations from members. No library in the survey is stopped by class-level annotation reads alone. The counts are call sites in the whole library, not in the code a program reaches.
- On the gateway survey, 69% of classes depend on libraries built on reflection or run-time bytecode generation (decision 0003).
- The metadata queries already work: status row "`Class` objects", with its fixtures.
- How often a program reflects does not change the cost. The cost is paid at build time, by every piece of code that touches a class reflection can reach: its fields can no longer be proven never written again or never null, and its methods and constructors can no longer be removed. A program that reflects on its game state once every few minutes to save it still reads that state every frame without those facts. The compiler also cannot tell rare use from use on every request, because both are the same call.

## Consequences

- The status row "Reflection" is `not planned`, kind "use this instead". Its probe still fails as before.
- Libraries built on reflective member access do not build here: Jackson and Gson data binding, Jdbi's mappers, injection frameworks that scan for annotations. Each needs a build-time form. Generated type descriptions for JSON are issue 80, in the 0.3 release.
- The gateway reaches 1.0 through build-time replacements for its reflective libraries, not through reflection support.
- No row on the status page yet shows a program built from generated code. The "Reflection" row points to "`Class` objects" until the JSON work adds such a row.
- `tests/status/demand-scope.toml` still counts `java.lang.reflect`, the `Class` member lookups and `Annotation` as deferred, under rules that cite decisions 0060 and 0153. Moving the declined members to its not-planned rules changes the "Without Not Planned" figures and needs a new measurement, so it follows this record.
- Issue 50, "Reflection and the libraries built on it", no longer describes planned work. Decision 0153 tracks the 14 `Class` metadata members and the atomic field updaters under it, and they need another issue.

Not settled here, each to be put to the same test by its own record:

- Dynamic proxies. Decision 0003 leaves open generating them at build time for interfaces the compiler can see. An `InvocationHandler` is handed a `Method`, so that design has to say what the object is.
- `java.lang.invoke` (issue 437). `javac`'s own bootstraps use method handles with constant targets, which the compiler resolves.
- Generic signatures at run time (`getGenericSuperclass`, `getGenericInterfaces`).
- `Class.forName` of a computed name, among the classes already in the program.
- The three atomic field updater classes, which name a field by a string that is usually a constant.

## What would reopen it

- A measurement showing that part 1 fails for some member access: a form whose targets the compiler resolves from constants and compiles to the direct call, with no member kept that the direct form would not keep. That form would be supported as `Class.forName` of a constant is.
- A library or program that needs no declined member access and is stopped only by reading an annotation from a `Class`. Keeping annotation values for the annotation types a program asks for is then weighed alone.
- A use of reflection, needed by the serverless or games target, for which no build-time form can be written. Part 2 then fails and the use gets its own record.
