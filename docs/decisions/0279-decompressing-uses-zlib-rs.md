# 0279: Decompressing uses zlib-rs

- Status: adopted
- Date: 2026-12-31
- Issue: #1150

## Decision

The engine behind `Inflater` and everything that uses it, such as `GZIPInputStream` and `ZipFile`, is zlib-rs, as it is for compressing (decision 0272). It replaces our Java translation of zlib (decision 0172), which is deleted.

- **All memory of an `Inflater` is Java arrays**, so the heap limit counts it and an abandoned one is collected.
- **The engine gets the data in arrays of our own.** At most 8 KB of input and 8 KB of output go through it at a time. Only the bytes it reports as finished are copied to the program's array. zlib-rs also changes some bytes after those, which a JVM doesn't. A dictionary is read from the program's array, and the engine keeps its own copy.
- **`end()` leaves the engine for the next `Inflater`**, one for each format, behind a weak reference.
- **`ByteBuffer` works** as input, output and dictionary, if it is on the heap. Direct buffers aren't supported yet (#51).

## Evidence

Measured on 2026-12-31 on one core of an i9-13900HX. Medians of seven runs.

| | Java translation | zlib-rs | OpenJDK 25 |
| --- | ---: | ---: | ---: |
| 100 MiB of text | 345 ms | 221 ms | 333 ms |
| 100 MiB of random bytes | 44 ms | 10 ms | 37 ms |
| A new stream of 200 bytes | 5.58 µs | 1.34 µs | 2.03 µs |
| of 1,000 bytes | 6.32 µs | 3.03 µs | 4.10 µs |
| of 5,000 bytes | 15.9 µs | 9.07 µs | 12.1 µs |
| of 20,000 bytes | 48.0 µs | 29.4 µs | 44.5 µs |
| One of 5,000 zip entries of 100 bytes | 8.78 µs | 2.27 µs | 7.37 µs |
| Data built to be slow, 10 MB of tiny blocks | 813 ms | 470 ms | 495 ms |

- **Same behaviour as the JVM on damaged data.** 108,806 damaged streams, 151,522 damaged gzip files and every way to split 750 small streams give the same bytes, counts, checksums, exceptions and messages. So do 100,000 streams built bit by bit and 90,851 random sequences of calls. One known difference is older than this change: when a `skip` of more than 512 bytes meets damaged data, our stream may read its source again where the JVM's doesn't, or the other way round. The first three groups ran again with the compiled program.
- **Memory safety.** The engine runs under AddressSanitizer and Miri, and with a collection at every allocation.
- **Size.** A program that decompresses grows by 57 to 64 KB. Two programs that don't are the same byte for byte.

## What is given up

- **A fault in the library can damage memory.** Before, it could only give a wrong result. This matters more here than for compressing, because the input often comes from outside.
- **When the output lies over input that is still unread**, each call uses the input as it was when the call started. On a JVM the output can overwrite it, and the call can fail or stop early. The status page lists this.
- Each open `Inflater` needs 16 KB more for the two arrays.

## What would reopen it

- A difference from the JVM on any input.
- A memory fault in zlib-rs that input can set off.
