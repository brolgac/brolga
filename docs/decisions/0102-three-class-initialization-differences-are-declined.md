# 0102: Three class-initialization differences found by review are declined

- Status: declined (use this instead: do not rely on the three behaviours below; each is on the status page)
- Date: 2026-12-12

## Decision

A conformance review of class initialization against JLS 12.4 found seven differences from the JVM. Four are fixed (issue 194). Three are declined:

1. **A failure's recorded stack trace is copied without calling `getStackTrace()`.** The JVM calls the exception's own `getStackTrace()` when it records a failed initialization, which can run Java code of an overriding class and gives the original and the recorded trace shared frame objects. Here the trace is shared directly.
2. **A lambda whose interface fails to initialize stays unusable.** On the JVM, a call site that was evaluated successfully in a nested call during its interface's initialization stays linked, so later evaluations work after the first throws. Here the lambda's class becomes erroneous with its interface, and every later evaluation throws `NoClassDefFoundError`. This widens the difference decision 0093 already records.
3. **The recorded failure message is cut at 2,037 bytes of modified UTF-8, as on the JVM, without the stray lead byte** the JVM leaves when the cut falls inside a character.

Adopted in the same change, and a constraint on later work: a class whose initializer is unobservable (a lambda that captures nothing, whose `<clinit>` only stores its one instance) carries `CLASS_INIT_CLINIT_FIRST`, and the runtime runs its `<clinit>` before its predecessors. The flag changes the layout of `ClassInitRecord`, which generated code reads through the runtime's own definitions.

## Evidence

- Item 1 was written and passes its fixture. Compile budget on a build host against the same run of `main`: hello +5.7% and nbody-1 +6.4% with the call, both over the 5% limit, against -1.8% and +4.1% without. Making `getStackTrace` reachable from the runtime's failure path pulls its callees into every program; reach rose from 5% to 13% of hello's compile.
- Item 2 on the JVM prints `42, failed, 1, 2` for the probe in the issue's report, and `42, failed, failed, failed` here. A fix would leave a lambda class initialized while an interface in its closure is erroneous. The optimizer's guard-erasure and load-elimination facts read "a guard of C passed" as "C's closure is initialized or in progress", and that reading was not traced through for such a class.
- Fixtures for the four fixed findings failed on `main` first. Nineteen cases the review found sound became the fixture `ClassInitControls`, which matches the JVM with no compiler change.

## What is given up

- An exception class that overrides `getStackTrace` and is thrown from a static initializer does not see that call.
- A program that keeps using a lambda after its functional interface's initializer threw gets `NoClassDefFoundError` where the JVM would run the lambda.
- The message of a recorded failure can differ from the JVM's in its last character.

## What would reopen it

For item 1, a program that overrides `getStackTrace` on an exception thrown from a static initializer, or a way to make the call that stays out of reach for programs without such an override. For item 2, a program that depends on it, together with a trace of the optimizer's facts for a class that is initialized over an erroneous interface.
