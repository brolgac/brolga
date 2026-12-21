# 0077: A JVM failure its own documentation rules out is not copied

- Status: declined
- Date: 2026-12-09

## Decision

Where the JDK documentation states a result and the JVM instead fails at an edge of its implementation, the library follows the documentation. Three cases found by a review pass are left unmatched:

- `PropertyResourceBundle(InputStream)` on input that ends in a truncated UTF-8 sequence, which includes a Latin-1 file whose last byte is above 0x7F. The documentation says malformed input is read again as ISO-8859-1. The JVM does that for every other malformed form probed and throws `MalformedInputException` for this one. Ours falls back.
- `new ByteArrayInputStream(buf, offset, length)` where `offset + length` passes the `int` range. The documentation gives the end as the smaller of `offset + length` and `buf.length`. On the JVM the sum wraps and `readAllBytes` dies with `OutOfMemoryError`. Ours stops at the array end.
- When a fail-fast iterator notices a change: `ArrayDeque.iterator().remove()` and the step at which `forEach` throws `ConcurrentModificationException`. The documentation calls the check best effort and binds no program to it.

Where the JVM's answer differs from the documentation but is a plain, repeatable value and no failure, the JVM stays the oracle (principle 7). A zero-length read from a closed `InputStream.nullInputStream()` returns 0 on both sides, although the documentation says every read throws after `close()`.

## Evidence

- Probes on OpenJDK 25, run on the JVM and on our build, in the triage of review answers 96 to 99 and 375 to 486: the `PropertyResourceBundle` probe with overlong, surrogate, too-large and truncated input; the `ByteArrayInputStream` programs for a span past the array and for a wrapping sum; the fail-fast probes. The fixtures `IoStreams` and `IteratorFailFast` hold the matched cases.
- No OpenJDK source was read. Each expected value came from the API documentation or a probe's output.

## What is given up

- A program that relies on the exception for a truncated properties file, or on the `OutOfMemoryError`, behaves differently here.
- The three cases have no fixture row, because a fixture's expected output is the JVM's.

## What would reopen it

- A reported program or surveyed library whose behaviour depends on one of the three failures.
- A change to the JDK documentation that states the failure.

## Amendment, 2026-12-11

The third case covers streams too. Two probes show the fail-fast check firing at a different step from the JVM's, and both stay unmatched for the same reason, that the documentation calls the check best effort:

- `tests/status/StreamSizedSinkOverflow.java`: a `HashSet` that grows while `toList`, `toArray` or `sorted` reads it. The JVM fills an array sized from the set's size and overflows it; ours collects every element and throws `ConcurrentModificationException`.
- `tests/status/StreamFailFastTiming.java`: where a change under a stream is noticed, for sorted sets, priority queues, vectors, deques and a list spliterator over a removed element.

The "Streams" status row shows both in its note and is `supported`. `parallel()` running sequentially is decision 0090.

