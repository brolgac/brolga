# 0053: The `Collections.synchronized*` wrappers are written here

- Status: adopted
- Date: 2026-12-07

## Decision

`Collections.synchronizedCollection`, `synchronizedList`, `synchronizedSet` and `synchronizedMap` return real wrappers from `jstdlib/java/util/SynchronizedCollections.java`, written for this project. Every method, default methods included, takes the wrapper's lock and delegates; a map's views share its lock.

This is a stated exception to "start from TeaVM": TeaVM's four methods at `96bc6bd` return their argument.

## Evidence

- On main `f6aecb0` a JVM-compared program showed the difference without threads: the wrapper was the same object as its argument, and `synchronizedList(null)` returned `null` where the JVM throws `NullPointerException`.
- Fixture `CollectionWrappers` (identity, equality, null arguments, every wrapper kind) differs from the JVM on 37 of 62 lines on that main and on none now.
- The behaviour is taken from the `Collections` API page and that fixture's JVM output. OpenJDK's source was not opened.
- Found by a read-only model review of the imported `java.util`, then confirmed by running both sides; the same pass confirmed 15 other defects in imported files, fixed in place and marked as hand edits in `classlib/imported.toml`.
- Threads (decision 0090, stage 5, issue 199): the lock map shows that every wrapper, view and default method locks the wrapper's mutex, as on the JVM (`synchronized_collections_lock_what_the_jvm_locks`, `sorted_synchronized_wrappers_lock_what_the_jvm_locks`). `SynchronizedWrappersYield` shows two threads excluded while a callback yields (`synchronized_wrappers_stay_atomic_when_a_callback_yields`). `synchronizedSortedMap`, `synchronizedNavigableMap` and `synchronizedNavigableSet` were added.

## What is given up

- **Mutual exclusion is untested.** (Tested since cooperative threads stage 5; see Evidence.) The compiler has no threads yet, so no program can show two threads excluded. The wrappers must be revisited with a concurrent fixture when threads land.
- 511 lines of our own to maintain in place of four one-line stubs.

## What would reopen it

- TeaVM replacing its stubs.
