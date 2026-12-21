# 0027: Class layouts and metadata are built for the classes a program uses

- Status: adopted
- Date: 2026-12-06

## Decision

A class is laid out, and its metadata emitted, only when the program instantiates it, initializes it, reaches one of its methods, or the runtime needs it. Subtype queries read an index built once over class ids. Interface ids and the subtype intervals are still computed over every class.

## Context

Compile cost grew with the library, not with the program (design principle 2). hello keeps 105 of the library's 863 classes, and the other 758 cost it 20.1% of its compile instructions; the gateway keeps 190 and paid 9.9%. Adding `LongStream` and `DoubleStream` put hello 3.8% over its budget entry though it reaches neither.

## Evidence

Release compiler, instructions retired, smallest of 5, on the reference machine, against main `13320e3`:

| Program | Before | After | Change |
| --- | ---: | ---: | ---: |
| hello | 3,361.3 M | 2,984.8 M | −11.2% |
| gateway | 11,057.4 M | 9,801.9 M | −11.4% |
| exp4j | 5,676.9 M | 5,267.8 M | −7.2% |
| nbody-1 | 8,162.1 M | 7,768.7 M | −4.8% |

- The hierarchy index alone is −8.85% on the gateway, where type-check elimination scanned every class per `instanceof`. Layout and metadata on demand are −9.85% on hello.
- No query's answer changed. With one compatibility change (lay out every enum) all ten binaries are byte-identical to main's, and `--check` JSON and the check-fixture findings are identical without it.
- A test compares the index with the old hierarchy walk for every pair of names in the whole library.

## Consequences

- An enum that is never instantiated, initialized or reached is no longer registered for `Class.getEnumConstants`. Before, its registration named an abort stub. When a program reaches the registry's one reader, reachability marks every enum's `values()` reached, so those enums are registered as before. The fixture `EnumConstantsUntouched` covers each library path to the reader.
- A class layout depends only on its superclass chain, its own members, the interface layouts and the intervals, so offsets and vtable slots do not depend on the order classes are first asked for.
- The compile budget is re-recorded downward with this change.
- Library additions that add classes, held since `primitive-streams`, can resume.

## What would reopen it

- A second reader of the enum registry that reachability does not know about.
- A layout input that depends on which other classes are laid out.
