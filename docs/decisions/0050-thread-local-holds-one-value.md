# 0050: `ThreadLocal` holds one value while one thread runs Java code

- Status: superseded by [0117](0117-thread-local-holds-one-value-per-thread.md)
- Date: 2026-12-07

## Decision

`java.lang.ThreadLocal` and `InheritableThreadLocal` are imported from TeaVM and hold one value per instance, not one per thread. Only one thread runs Java code, so this gives the JDK's results. The status page marks both classes "limited" (`[[limited_class]]` in `tests/status/features.toml`), and each class comment says the same.

Real per-thread storage must replace both classes before any thread can start. The check-mode test `thread_locals_hold_one_value_while_no_thread_can_start` passes only while the `Thread` constructor, `start`, `startVirtualThread`, `ofPlatform` and `ofVirtual` are all unresolved. The thread work replaces the classes, then deletes that test and its fixture.

## Evidence

- `brolgac --check` over 40 popular open-source library jars (2026-12-07): 18 reference `ThreadLocal` and 5 `InheritableThreadLocal`.
- Fixture `ThreadLocals` matches the JVM in JIT and both AOT modes.
- A planted `Thread.start()` made the forcing test fail with its instructions.

## What is given up

- Nothing observable today. Once threads exist, an unreplaced copy would share one value across threads without any error, which is why the forcing test exists.

## What would reopen it

- Any work that lets a second thread run Java code.

## Later changes

- 2026-12-10 (issue 109, decision 0081): `Thread`'s constructors resolve, because a shutdown hook is a `Thread` object. `start`, `startVirtualThread`, `ofPlatform` and `ofVirtual` stay unresolved, so still only one thread runs Java code. A hook runs on the main thread, and a `ThreadLocal` read in a hook gives its initial value, as on the JVM. What a program can observe that differs:

| What | JVM | Here |
| --- | --- | --- |
| Hooks | Run at the same time, order unspecified | One after another, registration order |
| A hook that never returns | Others still run | Later hooks never run |
| The main thread during hooks | Keeps running | Stopped where it was |
| A `synchronized` block or class initializer the signal interrupted | The hook waits for the lock | The hook sees the half-finished state |
| `Thread.currentThread()`, `isAlive`, `start`, `join` | Work | Unresolved, so the compile reports them |
| `getName`, default `Thread-N` names | | Same |
| A `Thread` subclass overriding `run` | | Same |
| Same `Thread` registered twice | `IllegalArgumentException` | Same |
| A hook already started | `IllegalArgumentException` | Cannot happen |
| `addShutdownHook(null)` | `NullPointerException` | Same type, different message |
| `Thread.toString()` | Thread details | `Object`'s form |
| `ThreadLocal` in a hook | Initial value | Same |
| `InheritableThreadLocal` in a hook | Copied when the `Thread` is constructed | The value when the hook runs; `childValue` is never called |
| `InheritableThreadLocal.set` in a hook | Changes that hook's copy. Later hooks and `main` still read their own. | Changes the one value. Later hooks read it, and it replaces `main`'s. |
| `InheritableThreadLocal.remove` in a hook | Removes that hook's copy. Later hooks and `main` still read their own. | Removes the one value. Later hooks read `initialValue()`, and `main`'s is gone. |
| Stack trace taken in a hook | Ends at the hook's thread | Ends at the hook runner |
