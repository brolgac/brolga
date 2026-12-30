# 0167: The checksums are written from their published definitions

- Status: adopted
- Date: 2026-12-21

## Decision

`CRC32`, `Adler32` and `CRC32C` are our own Java, in `jstdlib/java/util/zip/`, written from RFC 1952, RFC 1950 and RFC 3720. `Checksum`, `CheckedInputStream` and `CheckedOutputStream` are imported from TeaVM.

## Context

The library starts from TeaVM's classes (decision 0001). TeaVM's `TCRC32` and `TAdler32` only wrap JZlib, and TeaVM has no `CRC32C`. Importing the two would bring in JZlib, a second source with a licence header that `scripts/guards/classlib_import.py` doesn't recognize. Which code does the compression is still open (issue 398).

## Evidence

- The fixtures `ChecksumValues`, `ChecksumBuffers` and `CheckedStreams` match OpenJDK 25.
- In the review, our classes and the JDK's ran side by side in one JVM. 60,000 random sequences of 20 calls each, over arrays and over heap, read-only, sliced and direct buffers, gave the same value after every call.
- A program that uses one of the three classes links 3 to 4 KB for it.
- Over 100 MB, `CRC32` takes 10.5 times as long as on the JVM (59.8 against 5.7 ms), `CRC32C` 7.5 times and `Adler32` 1.3 times (one pinned core, median of three processes).

## What is given up

- Speed on the two CRCs. The JVM's figures suggest that it uses CPU instructions for them, which was not checked.
- Direct buffers are untested in a compiled program, because `ByteBuffer.allocateDirect` doesn't exist here (decision 0153).

## What would reopen it

Faster Java checksums that come with the compression code, or compiler support for the CRC and carry-less multiply instructions, which would replace the loops.

## Amendment (2026-12-29): long input goes to the processor's instructions

`CRC32` and `CRC32C` stay our own Java. On Linux on x86-64, a runtime function takes input of 16 bytes or more with the processor's instructions, where it has them:

- **Carry-less multiplication** (PCLMULQDQ) for whole 16-byte blocks of both. The method is that of Gopal and others (Intel, 2009), and every constant is computed from the polynomial when the runtime is compiled.
- **The instruction for CRC32C** (SSE4.2) for its input below 128 bytes and for the end of longer input. `CRC32` has no such instruction.

The tables take what is left, and everything on other processors and systems.

| 1 GB from the processor's cache | Before | Now | OpenJDK 25.0.5.1, warm |
| --- | ---: | ---: | ---: |
| `CRC32`, 8 KB at a time | 654 ms | 36 ms | 36 ms |
| `CRC32C`, 8 KB at a time | 655 ms | 36 ms | 37 ms |
| `CRC32`, 64 bytes at a time | 728 ms | 204 ms | 462 ms |
| `CRC32C`, 64 bytes at a time | 728 ms | 155 ms | 106 ms |

Median of seven processes, one performance core of an i9-13900HX, nothing else running. A program that uses one of the two classes has 2 KB more in it. A program without them keeps its size.

- **What is given up:** the two classes can no longer run beside the JDK's in one JVM, as the first review did, because they have a native method.
- **What would reopen it:** a machine to test on for Windows, where the same code should do, and for ARM64, which has instructions for both CRCs.
