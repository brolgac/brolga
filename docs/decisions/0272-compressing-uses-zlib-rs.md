# 0272: Compressing uses zlib-rs

- Status: adopted
- Date: 2026-12-30
- Issue: #1123

## Decision

The engine behind `Deflater` is [zlib-rs](https://github.com/trifectatechfoundation/zlib-rs) 0.6.10, zlib written in Rust. It replaces our Java translation (decision 0245). The owner chose it on 2026-12-29.

- **The runtime may link this library** beside `libc` and `libm`, through the crate `libz-rs-sys` with only its `std` feature. The rule for other libraries stays.
- **All memory of a `Deflater` is one Java `byte[]`** of 380 KB. The collector never moves an object, so the engine can keep addresses inside the array. The heap limit counts it, an abandoned `Deflater` is collected, and running out of memory throws `OutOfMemoryError`.
- **Java checks the arguments, and Rust gets at most a small piece at a time.** Between two pieces other threads and signals have their turn. No address of a caller's array is kept from one piece to the next.
- **`end()` leaves the engine for the next `Deflater`.** One raw and one wrapped engine wait behind a weak reference, so a collection can take them. A program that makes a `GZIPOutputStream` for each answer needs this, because a new array has to be cleared first.
- **The stream classes keep their state under a private lock.** While one thread compresses, another can have its turn, which couldn't happen before.

Decompressing uses it too since decision [0279](0279-decompressing-uses-zlib-rs.md).

## Context

Compressing took about 1.5 times as long as on OpenJDK. 0245 named zlib-rs as the alternative to measure when compression matters in a real program. An HTTP server that compresses its answers is one.

## Evidence

Measured on 2026-12-30 on one core of an i9-13900HX. Medians of seven runs.

| | Java translation | zlib-rs | OpenJDK 25 |
| --- | ---: | ---: | ---: |
| 64 MB of text at the default level | 3,785 ms | 769 ms | 2,662 ms |
| A gzip stream for each answer of 200 bytes | 13.1 µs | 8.4 µs | 5.5 µs |
| of 1,000 bytes | 18.7 µs | 10.9 µs | 8.2 µs |
| of 5,000 bytes | 55.9 µs | 25.4 µs | 25.2 µs |
| of 20,000 bytes | 276 µs | 116 µs | 156 µs |
| of 100,000 bytes | 1,758 µs | 706 µs | 1,161 µs |
| 100,000 deflated zip entries of 100 bytes | 812 ms | 850 ms | 463 ms |

- **Reading back.** 227,432 streams, at every level and strategy, are read back correctly by our decompressor and by OpenJDK's, and ours reads OpenJDK's. 9,200 random sequences of calls give the same exceptions, counts and checksums as on OpenJDK.
- **Reuse.** After each way in which a stream can end, at each level and strategy, the next stream has the same bytes as one from a new engine.
- **Memory safety.** The engine runs under AddressSanitizer and Miri, and with a collection at every allocation that overwrites freed memory.
- **Size.** A program that compresses grows by 102 KB, from 858 to 960 KB. The size of other programs stays the same.

## What is given up

- **The compressed bytes and their length differ from OpenJDK's.** A program that compares compressed files with stored ones sees that. This is how much larger (+) or smaller (−) our output is:

  | | Level 1 | Level 2 | Level 6, the default | Level 9 |
  | --- | ---: | ---: | ---: | ---: |
  | 8 MB of Java source | +22.0% | +0.2% | +1.5% | +0.1% |
  | 1.6 MB of HTML and Markdown | +26.2% | −1.3% | +1.0% | 0.0% |
  | 3.1 MB of JSON | +38.8% | −3.6% | −2.5% | +1.4% |
  | 8 MB of a native program | +22.1% | +2.8% | +3.6% | 0.0% |

- **Level 1 is a different trade.** It takes 18 ms for the Java source where OpenJDK takes 50 ms, and the output is larger. Level 2 takes 32 ms, and its output is 6% smaller than that of OpenJDK's level 1. Level 1 stays the library's fastest, because the documentation of `BEST_SPEED` promises the fastest compression and a program that wants smaller output can ask for level 2.
- A fault in the library can damage memory. Before, it could only give a wrong result.
- Small zip entries don't get faster.
- When the output lies over the input, each call compresses the input as it is when the call starts. The result can be read back. The status page lists it as a difference.
- Direct buffers aren't supported yet (#51).

## Licence

Zlib licence. The notices of both crates are in the release's `THIRD-PARTY` and `PROGRAM-NOTICES` files.

## What would reopen it

- A stream that can't be read back, or a finding of AddressSanitizer or Miri.
- A new version of the library that allocates outside the array. Each update repeats the tests named above.
- The library is no longer maintained.
