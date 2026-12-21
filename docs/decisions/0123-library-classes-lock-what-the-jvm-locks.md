# 0123: Library classes shared between threads lock what the JVM locks

- Status: adopted
- Date: 2026-12-13

## Decision

Every class this library provides that the JDK documents as safe for use by several threads locks the same monitors the JVM locks, around the same calls, and runs each callback (`equals`, `hashCode`, `toString`, `charAt`, a function argument) with the same monitors held or free. The classes are `StringBuffer`, `Vector`, `Stack`, `Hashtable`, `Properties`, the `Collections.synchronized*` wrappers and their views, `PrintStream`, `PrintWriter`, the buffered streams and readers, and the `InputStreamReader` and `OutputStreamWriter` pair. The rule is a generated table, the lock map, not a reading of the API pages.

Locking more than the JVM can deadlock where the JVM does not. Locking less breaks a caller who holds the object's monitor in order to make several calls into one step. So both directions count as bugs.

A program that can start no thread is unchanged. Its monitors are null checks, and every new path sits in a `Threads.cooperative()` arm.

## Context

Cooperative threads (decision 0090) switch at blocking calls, contended monitors and class-initialization waits, and a callback into the program can reach any of them. Stage 5 (issue 199) makes the library hold under such switches.

## Evidence

- Probe `tests/probes/lock_map/LockMapProbe.java` runs on the JVM with one carrier. It calls every public method of each class with arguments whose callbacks record which candidate monitors are held, and whether the call waits while another thread holds each candidate. `lock_map_jvm.txt` holds the answers. `lock_map.py` generates four fixtures (`LockMapBuffer`, `LockMapCollections`, `LockMapSorted`, `LockMapStreams`) that print the same rows from the native build. Tests: `string_buffer_locks_what_the_jvm_locks`, `synchronized_collections_lock_what_the_jvm_locks`, `sorted_synchronized_wrappers_lock_what_the_jvm_locks`, `streams_lock_what_the_jvm_locks`.
- Fixtures in which a callback yields mid-call, so that another thread runs: `BufferAppendYields`, `BufferReaders`, `CollectionCallbacksYield`, `SynchronizedWrappersYield`, `PrintWhole`, `HashtableDefaults`. Each prints only what holds under every legal interleaving and matches the JVM in all modes.
- `LibraryLocksWithoutTasks`: a program that uses these classes but starts no thread links none of the scheduler.
- Cost to a program with no threads, one pinned core of the build host (i9-13900HX), against main `e0608da`, checksums equal: `Hello` and `BenchLocks` instruction counts equal; `BenchLibrary` one-thread rows from +0.0% (`table`) to +1.9% (`lock`, 2 instructions per iteration) in instructions, and from 3% faster (`table`) to 5% slower (`lock`) in time.

## What is given up

- Six lock-map rows are skipped, each for a library gap that predates this stage: two for the missing `SortedMap.reversed()`, and four because a `TreeMap` range view calls the bound's `compareTo` where the JVM calls the stored key's.
- The table must be regenerated, and the fixtures with it, when a class gains a method.

## What would reopen it

- A class whose JVM locking changes in a later JDK. The probe shows it.
- Real OS threads (decision 0090's revisit before 1.0), when memory ordering joins locking.
