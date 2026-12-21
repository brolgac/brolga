# 0010: Collections are written in Java, not Rust

- Status: declined (Rust)
- Date: 2026-12-05

## Decision

`HashMap`, `ArrayList` and the rest of the collections stay Java source compiled by this compiler. They are not rewritten as Rust in the runtime.

## Context

The question was whether hot library classes would be faster as hand-written Rust behind runtime calls.

## Evidence

Reasoning only; nothing was built or measured.

- A collection calls back into Java constantly: `hashCode`, `equals`, `compareTo`, lambdas. From Rust each is a call across the runtime boundary that the optimizer cannot see through.
- Java source is visible to our optimizer. It inlines `get`, devirtualizes `hashCode` on a known key type, removes null and bounds checks, and scalar-replaces iterators. A runtime call is opaque to all of that.
- Rust code holding object references needs its own stack maps or handles for the collector, and its own coverage under stress mode, the sanitizers and Miri.
- The closed world lets the compiler drop the collection methods a program never calls. A Rust implementation links whole.

## Consequences

Collection speed comes from the optimizer and from the Java implementation's data layout (the pre-1.0 collections work), within the order rule of 0005.

## What would reopen it

A measured hot spot inside a collection that is pure computation with no callbacks into Java, such as a bulk copy or a hash of a byte range. That would be a runtime intrinsic for one operation, not a collection in Rust.
