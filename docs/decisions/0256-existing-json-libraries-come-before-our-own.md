# 0256: Existing JSON libraries come before one of our own

- Status: adopted
- Date: 2026-12-28
- Issue: #519

## Decision

Brolga adds what the JSON libraries that generate their code at compile time still miss. It does not ship a JSON library of its own for now.

The libraries are Jagger, which generates code that calls Jackson's streaming parser, and avaje-jsonb, which has its own parser. The owner agreed on 2026-12-28.

## Context

Reflective access to members is not planned (decision 0154), so a JSON library has to know a type's fields when the program is compiled. Issue #519 asked for such a library from this project. Libraries of this kind exist already, and they run on a JVM too, as design principle 11 asks.

## Evidence

A prototype of our own library and two existing ones wrote and read the same answers of the HTTP benchmark's shop. The times are medians of 15 samples on a busy machine, so only large differences count. The sizes and the allocated bytes are exact.

| Native | Prototype | Jagger 0.10.2 with jackson-core 2.23.1 | avaje-jsonb 3.17 |
| --- | ---: | ---: | ---: |
| Write one answer | 23 µs | 13 µs | 12 µs |
| Read one answer | 66 µs | 30 µs | 16 µs |
| Allocated by reading one | 37 KB | 4.6 KB | 3.4 KB |
| Program that writes a record | 0.78 MB | 2.6 MB | 4.1 MB |
| Program that also reads one | 1.2 MB | 5.8 MB | 6.4 MB |

Neither existing library builds unchanged. Each was tried with one missing call patched out of its jar, and then every test program built and printed what it prints on the JVM.

| Library | Missing | Issue |
| --- | --- | --- |
| jackson-core 2 | `SoftReference` | #1014 |
| jackson-core 3 | `MemorySegment.ofArray` | #1033 |
| avaje-jsonb | `TypeVariable.getGenericDeclaration` | #1032 |

## Consequences

- A program that uses JSON is 2 to 5 MB larger than with the prototype. #1034 looks for what fills it.
- The prototype refused a number that does not fit its field and a missing number. With their default settings the existing libraries take both. Their stricter settings were not tried.
- The HTTP benchmark's shop moves to one of these libraries once it builds.

## What would reopen it

- The sizes stay above what small programs can accept after #1034.
- One of the libraries stops being maintained, or its next version needs reflection.
- A program needs the strict reading and no setting of an existing library gives it.
