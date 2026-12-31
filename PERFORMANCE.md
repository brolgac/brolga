# Performance

This page compares brolga with OpenJDK 25 and GraalVM Native Image, which also compiles Java ahead of time into native executables. Everything here was measured on 2026-12-30, except for the build times of 173 programs, which are from 2026-12-19. brolga 0.2.0 is shown alongside this version.

On one core, brolga runs nine of ten small programs faster than OpenJDK and is level on the tenth. Compared with Native Image, brolga is faster on six, slower on three, and level on one. It uses less than a quarter of OpenJDK's peak memory on all ten, and brolgac builds them 8 to 59 times faster than Native Image, though that lead shrinks as programs grow.

Those ten programs all finish in under two seconds. A [small HTTP server](#an-http-server) below tests a five-minute run under rising load. [What these numbers leave out](#what-these-numbers-leave-out) covers the gaps in these tests, and [Methodology](#methodology) describes the programs and how we measured.

## Run time

This chart shows each program's run time as a share of OpenJDK's time on one core, comparing brolga, brolga 0.2.0, and Native Image. Shorter bars are better.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/performance/run-time-dark.svg">
  <img alt="Run time of each program as a share of OpenJDK's on one core, for brolga, brolga 0.2.0 and Native Image. The table below has the numbers." src="docs/performance/run-time-light.svg">
</picture>

The table gives total run time in milliseconds from process start to exit, so lower numbers are better.

| Program | OpenJDK | OpenJDK, all cores | Native Image | brolga 0.2.0 | brolga |
| --- | ---: | ---: | ---: | ---: | ---: |
| Hello world | 16.8 | 30.0 | 1.2 | 0.7 | 0.6 |
| YAML | 1,439.7 | 440.1 | 328.2 | 477.1 | 437.5 |
| JSON | 278.5 | 130.2 | 79.2 | 71.2 | 62.1 |
| Expressions | 185.9 | 89.2 | 52.6 | 38.0 | 36.2 |
| Havlak | 350.4 | 168.9 | 64.8 | 80.0 | 80.0 |
| Storage | 66.8 | 69.5 | 36.0 | 39.9 | 39.9 |
| Small objects | 47.0 | 54.0 | 45.1 | 38.0 | 38.0 |
| n-body | 142.8 | 143.8 | 102.7 | 99.4 | 99.6 |
| fannkuch-redux | 223.1 | 238.2 | 224.4 | 224.2 | 221.7 |
| Orbit | 1,470.7 | 1,483.7 | 1,430.8 | 1,429.9 | 1,429.9 |

brolga beats Native Image on six programs, including JSON and Expressions, and loses on YAML, Havlak, and Storage. When OpenJDK can use every core, it can compile while the program runs, which makes it about as fast as brolga on YAML.

Limiting Native Image's heap changes speed as well as memory. At the smallest positive `-Xmx` value tested, JSON drops to 69.2 ms, Expressions to 41.3 ms, and Storage to 27.1 ms, while Havlak slows to 102.1 ms.

## Peak memory

This chart compares peak physical memory in MiB for brolga, brolga 0.2.0, Native Image with its default heap, and OpenJDK on one core. Shorter bars are better.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/performance/memory-dark.svg">
  <img alt="Peak memory of each program in MiB, for brolga, brolga 0.2.0, Native Image and OpenJDK. The table below has the numbers." src="docs/performance/memory-light.svg">
</picture>

The table reports peak memory in MiB for the whole process, where lower is better.

| Program | OpenJDK | OpenJDK, all cores | Native Image | Native Image, lowest heap setting | brolga 0.2.0 | brolga |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Hello world | 39 | 40 | 6 | 6 | 3 | 3 |
| YAML | 83 | 209 | 59 | 16 | 19 | 16 |
| JSON | 61 | 127 | 54 | 11 | 5 | 5 |
| Expressions | 57 | 81 | 55 | 11 | 5 | 5 |
| Havlak | 75 | 129 | 64 | 16 | 12 | 12 |
| Storage | 51 | 62 | 54 | 11 | 4 | 4 |
| Small objects | 44 | 54 | 7 | 7 | 3 | 3 |
| n-body | 44 | 44 | 10 | 10 | 4 | 4 |
| fannkuch-redux | 43 | 44 | 7 | 7 | 3 | 3 |
| Orbit | 50 | 61 | 7 | 7 | 3 | 3 |

brolga uses 3 to 16 MiB across the ten programs. A Native Image binary only needs about 6 MiB to run, so most of the 54 to 64 MiB it uses on five programs is garbage it hasn't collected yet because its default heap limit is [80% of the machine's memory](https://www.graalvm.org/jdk25/reference-manual/native-image/optimizations-and-performance/MemoryManagement/). When `-Xmx` caps its heap at the smallest positive limit tested, Native Image drops to 6 to 16 MiB on every program here and uses as much memory as brolga on YAML.

## Build time

This chart plots build time against Java source lines for 173 programs that both compilers can build. Each program appears as a pair of dots, and lower dots mean faster builds.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/performance/build-time-dark.svg">
  <img alt="Build time against Java source lines for 173 programs. brolga takes 0.3 to 4.2 seconds and Native Image takes 12.4 to 18.3 seconds." src="docs/performance/build-time-light.svg">
</picture>

brolgac takes 0.3 to 4.2 seconds across these programs, and Native Image takes 12.4 to 18.3 seconds. Starting from about 0.3 seconds for brolgac and 13 seconds for Native Image, each compiler adds about 3 seconds per 1,000 methods. Those per-method figures come from the [results table](tests/benchmarks/native-image/results.md), which also holds the method counts from `brolgac --check`. Only four of the 173 programs have more than 200 methods, so the per-method rate is a rough one. The horizontal axis counts nonblank, noncomment Java source lines for classes `javac` emitted, including libraries compiled from source with the program and excluding the JDK and prebuilt jars.

The table gives build times in seconds for the ten programs on this page. Both compilers start from class files, so `javac` runs first either way.

| Program | `javac` | Native Image adds | brolgac 0.2.0 adds | brolgac adds |
| --- | ---: | ---: | ---: | ---: |
| Hello world | 0.3 | 12.6 | 0.2 | 0.2 |
| YAML | 0.8 | 17.8 | 2.3 | 2.3 |
| JSON | 0.4 | 12.6 | 0.3 | 0.3 |
| Expressions | 0.4 | 13.1 | 0.4 | 0.4 |
| Havlak | 0.4 | 12.7 | 0.3 | 0.3 |
| Storage | 0.3 | 12.6 | 0.2 | 0.2 |
| Small objects | 0.3 | 12.4 | 0.2 | 0.2 |
| n-body | 0.3 | 16.9 | 0.5 | 0.6 |
| fannkuch-redux | 0.3 | 12.6 | 0.2 | 0.2 |
| Orbit | 0.3 | 12.4 | 0.2 | 0.2 |

brolgac also builds its class library once after it is installed, which took 6.0 seconds.

## An HTTP server

We also measured a small shop running on the JDK's own HTTP server on 2026-12-30. Every request looks up 60 products, sorts them, and answers with JSON. Native Image runs twice here, once built by GraalVM Community Edition and once by Oracle GraalVM. The [results](tests/benchmarks/http-server/results.md) also include Oracle's profile-guided optimization (PGO) and OpenJDK with smaller heaps. brolga 0.2.0 isn't in these charts because it had no HTTP server.

### Requests a second

When requests come in faster than a server can answer them, they pile up and every client waits longer and longer. This chart shows the highest load each server sustains before that happens, measured as the most requests a second where 99% of answers still arrive within 10 ms (a `p99` latency under 10 ms). Longer bars are better.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/performance/http-within-dark.svg">
  <img alt="The most requests a second each server keeps up with. On one core, brolga reaches 36,212, Native Image 26,229, Native Image from Oracle 31,598, and OpenJDK 36,541. On four cores, brolga reaches 37,493, Native Image 103,035, Native Image from Oracle 124,837, and OpenJDK 140,035." src="docs/performance/http-within-light.svg">
</picture>

On one core, brolga and OpenJDK keep up with about the same number of requests. On four cores, brolga handles hardly more than on one, because the threads of a brolga program take turns on one core. There, OpenJDK keeps up with 3.7 times as many as brolga.

### Latency under load

This chart shows end-to-end latency over five minutes on one core, measured from the moment a request is due until the client has the whole response. The load starts at 5,000 requests a second and rises every minute, tracking `p50` (the median request) through the slower tail (`p90`, `p99`, and `p99.9`). Lower lines are better.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/performance/http-response-one-dark.svg">
  <img alt="End-to-end latency of four servers on one core at p50, p90, p99 and p99.9. Up to 20,000 requests a second the p50 of all four is 0.1 ms or lower." src="docs/performance/http-response-one-light.svg">
</picture>

Up to 20,000 requests a second, `p50` is 0.1 ms or lower for all four servers. At those loads, brolga's `p99` is 0.6 to 0.7 ms, while the others sit at 0.1 to 0.6 ms once they are warm. OpenJDK's `p99` hits 0.14 seconds during its first minute while it warms up.

At 35,000 requests a second, brolga and OpenJDK keep up, with `p99` latencies of 1.5 ms and 3.5 ms. Both Native Image builds fall behind at that rate, so waits grow by the second. With PGO, Native Image keeps up too, with a `p99` of 6.2 ms.

### Memory

This chart tracks memory use for the same four servers on one core during those five minutes. Lower is better.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/performance/http-memory-one-dark.svg">
  <img alt="Memory of the four servers on one core during the same five minutes." src="docs/performance/http-memory-one-light.svg">
</picture>

brolga uses 21 MiB throughout. The Native Image servers peak at 72 and 76 MiB in the first minute and settle at 38 to 43 MiB, and OpenJDK takes 86 to 94 MiB.

How much memory OpenJDK needs depends on how much heap it is given. On four cores it peaks at 208 MiB with its default heap. Limited to a 32 MB heap, it peaks at 126 MiB and can still handle 97% of the peak load it handles with the default.

### Compared with Go and Rust

We also wrote the same shop in Go on `net/http` and in Rust on axum, each in the usual style for its language. All three servers send the same bytes.

The first chart shows the most requests a second each server keeps up with on one core. Longer bars are better.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/performance/http-within-languages-dark.svg">
  <img alt="The most requests a second each server keeps up with on one core. brolga reaches 36,212, Go 40,441, and Rust 88,845." src="docs/performance/http-within-languages-light.svg">
</picture>

Go keeps up with 12% more requests than brolga, and Rust keeps up with 2.5 times as many.

The next chart shows end-to-end latency on one core as the load climbs from 5,000 to 35,000 requests a second. Lower lines are better.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/performance/http-response-languages-dark.svg">
  <img alt="End-to-end latency of the shop in brolga, Go and Rust on one core as requests rise from 5,000 to 35,000 a second." src="docs/performance/http-response-languages-light.svg">
</picture>

At 35,000 requests a second, `p99` is 0.05 ms for Rust, 1.5 ms for brolga, and 2.3 ms for Go. Across the run, Rust needs 9 MiB of memory, Go needs 19 MiB, and brolga needs 21 MiB.

[results.md](tests/benchmarks/http-server/results.md) has every number, the same ramp on four cores, the build options, and how to run it.

## What these numbers leave out

- OpenJDK keeps optimizing while a program runs, so we expect it to win in programs that run for minutes or hours.
- Only the HTTP server uses more than one Java thread, and threads in a brolga program take turns on one core.
- The largest program we ran has 892 methods of its own, and the largest we built has 998.
- The ten programs make their own input and print a short result, and the HTTP server is only reached from the same machine.
- Only the HTTP server was measured with Oracle GraalVM, which has a stronger optimizer than the Community Edition and can optimize from a recorded profile.
- Native Image runs far more of Java than brolgac does, and part of brolgac's faster build comes from doing less.

## Methodology

### The programs

Three are real open-source libraries with a small driver, four come from public benchmark suites, and three are our own.

| Program | What it does | From |
| --- | --- | --- |
| Hello world | Prints one line | [Ours](tests/budget/Hello.java) |
| YAML | Writes 200 records as YAML, then reads and writes them 40 times | [snakeyaml-engine](https://github.com/snakeyaml/snakeyaml-engine) |
| JSON | Writes 200 records as JSON, then reads and writes them 300 times | [minimal-json](https://github.com/ralfstx/minimal-json) |
| Expressions | Parses a formula 2,000 times and evaluates it 100 times after each | [exp4j](https://github.com/fasseg/exp4j) |
| Havlak | Finds the loops in a control-flow graph | [Are We Fast Yet](https://github.com/smarr/are-we-fast-yet) |
| Storage | Builds trees of nested arrays, 400 times | [Are We Fast Yet](https://github.com/smarr/are-we-fast-yet) |
| Small objects | Makes 5 million two-field objects, then fills and sums an array 10,000 times | [Ours](tests/benchmarks/BenchAblation.java) |
| n-body | Simulates planets for 2 million steps | [Benchmarks Game](https://salsa.debian.org/benchmarksgame-team/archive-alioth-benchmarksgame) |
| fannkuch-redux | Flips permutations of 10 numbers | [Benchmarks Game](https://salsa.debian.org/benchmarksgame-team/archive-alioth-benchmarksgame) |
| Orbit | Moves a point 300 million steps with short-lived records | [Ours](tests/benchmarks/BenchOrbit.java) |

The next table shows what each program puts under load, how many methods it reaches, and how much memory it asks to allocate.

| Program | Mostly exercises | Own methods | Library methods | Allocates |
| --- | --- | ---: | ---: | ---: |
| Hello world | Startup | 1 | 200 | 0.2 MB |
| YAML | Strings, collections, interface calls | 892 | 2,192 | 438 MB |
| JSON | Strings, collections | 162 | 329 | 78 MB |
| Expressions | Parsing, many small objects | 150 | 501 | 83 MB |
| Havlak | Collections, object graphs | 115 | 239 | 187 MB |
| Storage | Allocation, garbage collection | 10 | 233 | 96 MB |
| Small objects | Removing allocations and bounds checks | 5 | 201 | 120 MB |
| n-body | Floating-point arithmetic | 11 | 694 | 0.6 MB |
| fannkuch-redux | Integer arithmetic, array access | 2 | 226 | 0.3 MB |
| Orbit | Removing allocations, floating-point arithmetic | 10 | 200 | 76,800 MB |

**Own methods** are the methods of the program and its libraries that can be reached from `main`, and **Library methods** are the reachable methods in brolga's Java class library. `brolgac --check` counts both. **Allocates** is the total memory the source code asks for over the run rather than what is in use at once. We measured it on OpenJDK with the optimizing compiler off because that compiler removes some allocations, including nearly all of Orbit's.

### Machine and versions

| Item | Value |
| --- | --- |
| Processor | Intel Core i9-13900HX, 32 logical CPUs |
| Memory | 31 GiB |
| brolgac | commit `de143f4b`, and the 0.2.0 release |
| OpenJDK | 25.0.5.1 |
| Native Image | GraalVM Community Edition 25.0.5.1 |

### How we measured

- **Run time** is the median of 30 runs after 3 warmup runs that don't count, covering the whole process from start to exit.
- **Peak memory** is the most physical memory the process used at any point.
- **Build time** is the median of 5 builds.
- Programs run on one core except in the "all cores" columns, while builds can use every core and Native Image does.
- OpenJDK runs with `-XX:-UsePerfData` to disable a monitoring file, and every other run uses its defaults except the lowest-heap column. That column runs the same Native Image binary with `-Xmx1`, the smallest positive value Native Image accepts, though the process uses more memory than that one-byte limit.
- Each program runs in a container with 2 GB of memory and no network, and starting the container isn't counted.
- Every program printed the same output in every column, and the script fails if one doesn't.

### Run it yourself

`scripts/native_image_compare.py` builds and measures these benchmarks, and it needs Docker and the GraalVM image. Every number is in [results.md](tests/benchmarks/native-image/results.md), including the spread across runs and two more Native Image settings. The build-time chart uses a separate 173-program run from 2026-12-19, which the results table labels.
