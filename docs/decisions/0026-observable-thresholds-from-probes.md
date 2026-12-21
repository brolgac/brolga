# 0026: A size threshold a program can observe is taken from a probe

- Status: adopted; the owner accepted the numbers for now (2026-12-06)
- Date: 2026-12-06

## Decision

`Collections.binarySearch`, `rotate` and `reverse` switch from indexed access to iterators at list sizes 5,000, 100 and 18, as the JVM does. The numbers stay because a probe that names no size finds them. A threshold that no program can observe is ours to choose by measurement and is never taken from the JDK.

## Context

The API documentation describes each algorithm and says a "large" sequential list is walked by iterators. It does not give the sizes. The implementer first wrote the three numbers from memory of the JDK, which `AGENTS.md` rules out as a derivation. A user's `List` class can count the calls made to it, so the size at which the calls change is behaviour that the JVM, as the oracle, defines.

## Evidence

`tests/probes/SwitchSizes.java` passes an instrumented sequential list to each operation at every size from 2 to 200,000 (`binarySearch`) or 20,000 (`rotate`, `reverse`), counts `get`, `set` and `listIterator` calls, and prints each size where the kind of access changes. No size appears in its source. On OpenJDK 25 each operation changes exactly once: 5,000, 100 and 18. The fixtures `CollectionsBinarySearch` and `CollectionsReverseRotate` pin the calls either side of each size, 57 and 182 lines matching the JVM.

The same rule gave `indexOfSubList` and `lastIndexOfSubList` their switch at 35 elements: `tests/probes/SubListAccess.java` sweeps sequential sources of 1 to 400 elements and names no size.

## Consequences

- The rule for later work: recall is never the derivation. A number recalled from the JDK is removed unless a probe that does not name it finds it in observable behaviour.
- Given up: the freedom to tune these three sizes for our own collections.
- The implementations follow the documented algorithms and were written from the documentation and the probes' call logs.

## What would reopen it

- The owner's observation: the probe was written after the numbers were recalled, so it confirms them and does not independently derive them. He is "not too worried about these numbers for now".
- Deriving our own best switch sizes by measurement on the corpus, which he raised as interesting. That would trade matching the JVM's observable calls for sizes tuned to our collections.
