# 0274: A closed stream may keep its data while the program holds the stream

- Status: declined
- Date: 2026-12-30
- Issue: #1184

## Decision

A stream that was closed before it was read to its end keeps its source, for as long as the program keeps the stream object. On OpenJDK 25 the source can be collected then. We don't copy that.

What to do instead: drop the stream object after `close`. A stream in a `try` statement or in a chain of calls isn't kept anyway.

## Evidence

Measured with 384 streams over 256 KB each, kept in a list on a heap of 32 MB: OpenJDK finishes, a program built here runs out of memory. 0.2.0 behaves the same.

Two ways to repair it were tried or worked out on 2026-12-30.

- **`close` lets go of everything.** Then each iterator and each step of a pipeline has to hold for itself what it still needs, in all four kinds of stream. The first version of this passed the tests, and a reviewer found three kinds of program that worked before and failed with a `NullPointerException`: an iterator of an empty `limit`, the size of a `concat`, and a stream that is closed by a function of its own pipeline.
- **`close` lets go only when nothing can read any more.** That rule is simple, but it doesn't help the programs in question, because they still hold an iterator. It also needs a change at 42 places.

The documentation of `BaseStream.close` says that the close handlers run. It says nothing about memory.

## What is given up

Memory, in a program that collects closed streams instead of dropping them.

## What would reopen it

A real program that runs out of memory this way.
