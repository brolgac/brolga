# 0282: A program can read the annotations of a class

- Status: adopted by the owner on 2026-12-31
- Date: 2026-12-31
- Issue: #1273
- Supersedes: what 0154 says about annotations on a class. Annotations on methods, fields, constructors and parameters stay not planned

## Decision

The seven methods of `Class` that read annotations work for every class and every annotation: `getAnnotation`, `getAnnotations`, `getAnnotationsByType`, `isAnnotationPresent` and the three `getDeclared…` forms. A call through `AnnotatedElement` works too.

**How it works.** At build time the compiler reads the annotations from the class files. For each one that the program can ask for it writes a small Java class that creates the annotation. These classes are compiled like the program's own, so the compiler still sees every call and every field that is read.

**What a program pays for.** An annotation is kept if the program can reach both its class and its type, or if it lists all annotations of a class. A program that doesn't read annotations stays the same, byte for byte.

**Reading one annotation loads only what that annotation needs.** Take a class with `@Table(Kind.USER)` and `@Query("…")`, and a program that reads only `@Query`. OpenJDK loads the enum `Kind` as well and runs its static initializer. brolga doesn't. The specification allows both: the language specification says in 12.4.1 that "certain reflective methods" initialize classes, and names neither the methods nor the classes. The JVM specification says the same in 5.5, and the pages of `AnnotatedElement` and `Annotation` don't mention it. A program notices only if the enum's static initializer does something visible, such as printing.

**OpenJDK's own marker is left out.** OpenJDK puts an undocumented annotation from an internal package on classes such as `Optional` and `LocalDate`. `Optional.class.getAnnotations()` returns it there and returns nothing here.

**Annotations a program implements itself.** A program can implement `AnnotatedElement` and an annotation by hand. Repeated annotations in such a container are found too. If the container's `value()` throws, `AnnotationFormatError` is thrown with that exception as its cause. OpenJDK puts an `InvocationTargetException` in between, because it calls the method by reflection.

**Arrays.** An annotation returns a new copy of an array each time. Empty arrays are shared, as on OpenJDK, because nobody can change them.

## Evidence

- 0154 declined annotations because most of them sit on members, and no library in its survey was stopped by those on classes alone. It said that such a program would reopen the question. avaje-inject is one: it writes its code at build time, and at run time it only asks a class for its name annotation (`SuppliedBean.name`, #720).
- On OpenJDK 25, asking a class for one annotation that it doesn't have initialized 1, 8, 64 and 256 enums when the class had that many other annotations with an enum.
- 24 programs that don't read annotations are identical before and after: 14 benchmarks and 10 fixtures.
- The annotations of 869 library classes were compared with OpenJDK's. 30 differ, all by the internal marker.
- Reading an annotation takes 23 ns, and 17 ns if the class doesn't have it. OpenJDK needs 3 ns and 2 ns in the same measurement.

## What is given up

- Code that relies on the initializers of unrelated enums behaves differently. The status page lists it.
- Reading an annotation is slower than on OpenJDK. Libraries mostly do it once at the start.
- A program that lists all annotations of a class keeps those of every class it can reach.

## What would reopen it

- A program that reads annotations often enough for the time to matter.
- A library that reads annotations of members, where 0154's test gives another answer.
