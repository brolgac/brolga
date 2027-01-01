# An HTTP server under rising load

Measured on 2026-12-30 in one session on an Intel Core i9-13900HX (32 threads, limited to 65 W), with the machine to the benchmark alone.

[cold-start.md](cold-start.md) has how long the same server takes to start, and what it does when a request fails.

## The server

`Shop.java` uses the JDK's own `com.sun.net.httpserver` with one virtual thread for each request. `GET /orders/N` looks up 60 of 20,000 products, filters and sorts them, and answers with about 1.7 KB of JSON.

The same shop is in `go/`, on Go's `net/http`, and in `rust/`, on axum. Both are written the usual way for their language and not tuned to be the fastest there is. All three send the same bytes, which `same.py` checks.

## Versions and build options

| Server | Version | Built with |
| --- | --- | --- |
| brolga | brolgac commit `d61ddc8d`, shortly before 0.3 | no options, the default optimized build |
| OpenJDK | Temurin 25.0.5.1 | not built, started with `java -cp classes Shop` |
| OpenJDK (-Xmx100m) | Temurin 25.0.5.1 | the same with `-Xmx100m` |
| Native Image | GraalVM Community Edition 25.6.5.1 (JDK 25.0.5.1) | `--add-modules jdk.httpserver` |
| Native Image (Oracle) | Oracle GraalVM 25.6.5.1 (JDK 25.0.5.1) | `--add-modules jdk.httpserver -O3` |
| Native Image (Oracle+PGO) | Oracle GraalVM 25.6.5.1 (JDK 25.0.5.1) | `--add-modules jdk.httpserver --pgo=shop.iprof` |
| Go | 1.27.5 | `go build` |
| Rust | 1.100, axum 0.8.9 | `cargo build --release` |

Profile-guided optimization exists only in Oracle GraalVM. A profile turns on `-O3`, so the Oracle build without one asks for it, and those two lines differ in the profile alone. Without a profile the build reports `PGO: ML-inferred`. The profile comes from 30 seconds of the same requests on an instrumented build, at up to 5,000 a second. `build.sh` has the exact commands. The measured builds of Native Image and Native Image (Oracle+PGO) also passed `--no-fallback`, which this version reports as having no effect.

## Setup

- Each server starts cold in a container with 2 GB of memory, and runs with its default settings, apart from OpenJDK's heap where a row names it. One core is CPU 0, four are CPUs 0, 2, 4 and 6.
- The load generator, `load.rs`, runs beside it on CPUs 8, 10, 12 and 14, with 128 connections over loopback.
- A ramp has five steps of 60 seconds. Requests come at random moments with the step's mean rate.
- Latency is end to end, as the client sees it: from the moment the request was due until the whole response has arrived. A server that falls behind can't hide it, and requests from one step can still wait in the next.
- CPU is a share of one core, so four cores can reach 400%. OpenJDK chooses its serial collector on one core.

## Maximum throughput

Requests a second with 128 connections that never pause. Each of the three rounds starts a fresh server, runs for 20 seconds and counts the last 5.

| Server | One core | Four cores |
| --- | ---: | ---: |
| brolga | 35,383, 41,385, 41,586 | 41,543, 41,659, 42,842 |
| Go | 41,405, 41,478, 42,290 | not run |
| Rust | 90,921, 91,123, 96,374 | not run |
| Native Image | 27,541, 27,609, 28,110 | 121,124, 121,218, 121,388 |
| Native Image (Oracle) | 33,072, 33,261, 33,317 | 138,315, 138,708, 140,843 |
| Native Image (Oracle+PGO) | 37,392, 37,517, 37,748 | 155,686, 157,024, 157,333 |
| OpenJDK | 38,374, 38,464, 38,752 | 160,312, 164,747, 166,851 |
| OpenJDK (-Xmx100m) | 38,485, 38,831, 39,142 | 163,889, 164,610, 164,907 |

One of brolga's three rounds on one core stayed 15% below the other two. We don't know why yet.

## Throughput with a p99 under 10 ms

The most requests a second that a server answers while 99 of 100 answers arrive within 10 ms of the moment they were due. `within.py` warms each fresh server up at full load, then raises the load in nine steps of 20 seconds from 80% to 100% of its maximum. The number is the last step before the first one that misses the limit, so the steps are 2.5% of the maximum apart. Three rounds.

| Server | One core | Four cores |
| --- | ---: | ---: |
| brolga | 35,177, 36,212, 36,212 | 36,452, 37,493, 37,493 |
| Go | 39,404, 40,441, 40,441 | not run |
| Rust | 88,845, 88,845, 88,845 | not run |
| Native Image | 22,777, 26,229, 26,229 | 103,035, 103,035, 106,066 |
| Native Image (Oracle) | 31,598, 31,598, 31,598 | 124,837, 124,837, 128,305 |
| Native Image (Oracle+PGO) | 30,952, 35,641, 35,641 | 137,396, 141,322, 145,247 |
| OpenJDK | 36,541, 36,541, 37,502 | 135,916, 140,035, 144,154 |

## Less memory for OpenJDK

Requests a second at full load as above, and the most memory the whole process used. The rows of brolga, Native Image, the default heap and `-Xmx100m` are the median of three rounds. The others are one round each, so a difference of a few percent means nothing.

| Server | One core | Peak memory | Four cores | Peak memory |
| --- | ---: | ---: | ---: | ---: |
| brolga | 41,385 | 22 MiB | 41,659 | 22 MiB |
| Native Image | 27,609 | 67 MiB | 121,218 | 71 MiB |
| Native Image (Oracle+PGO) | 37,517 | 63 MiB | 157,024 | 83 MiB |
| OpenJDK, default heap | 38,464 | 94 MiB | 164,747 | 208 MiB |
| OpenJDK, `-Xmx100m` | 38,831 | 94 MiB | 164,610 | 141 MiB |
| OpenJDK, `-Xmx64m` | 38,563 | 94 MiB | 148,819 | 145 MiB |
| OpenJDK, `-Xmx60m` | 38,581 | 95 MiB | 162,159 | 138 MiB |
| OpenJDK, `-Xmx48m` | 38,314 | 96 MiB | 157,264 | 133 MiB |
| OpenJDK, `-Xmx32m` | 39,198 | 94 MiB | 158,995 | 126 MiB |
| OpenJDK, `-Xmx24m` | 37,832 | 92 MiB | 104,564 | 110 MiB |
| OpenJDK, `-Xmx16m` | 38,585 | 89 MiB | 56,041 | 114 MiB |
| OpenJDK, `-Xmx24m`, serial collector | 38,234 | 92 MiB | 142,501 | 105 MiB |
| OpenJDK, `-Xmx24m`, serial, C1 only | 22,967 | 67 MiB | 85,639 | 72 MiB |

"C1 only" is `-XX:TieredStopAtLevel=1`, which leaves out the JVM's optimizing compiler. Without `-XX:+UseSerialGC`, OpenJDK takes the G1 collector on four cores.

## One core

| Requests/s | Server | p50 | p90 | p99 | p99.9 | Answered | CPU | Peak memory |
| ---: | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 5,000 | brolga | 0.03 ms | 0.07 ms | 0.60 ms | 0.77 ms | 100% | 17% | 21 MiB |
| 5,000 | Go | 0.03 ms | 0.07 ms | 0.10 ms | 0.27 ms | 100% | 17% | 19 MiB |
| 5,000 | Rust | 0.02 ms | 0.06 ms | 0.07 ms | 0.15 ms | 100% | 10% | 9 MiB |
| 5,000 | Native Image | 0.04 ms | 0.08 ms | 0.13 ms | 1.38 ms | 100% | 30% | 72 MiB |
| 5,000 | Native Image (Oracle) | 0.03 ms | 0.07 ms | 0.11 ms | 2.18 ms | 100% | 27% | 76 MiB |
| 5,000 | Native Image (Oracle+PGO) | 0.03 ms | 0.07 ms | 0.11 ms | 1.35 ms | 100% | 26% | 69 MiB |
| 5,000 | OpenJDK | 0.03 ms | 0.07 ms | 144 ms | 346 ms | 100% | 28% | 94 MiB |
| 5,000 | OpenJDK (-Xmx100m) | 0.03 ms | 0.07 ms | 126 ms | 328 ms | 100% | 28% | 98 MiB |
| 12,500 | brolga | 0.03 ms | 0.06 ms | 0.69 ms | 0.77 ms | 100% | 35% | 21 MiB |
| 12,500 | Go | 0.03 ms | 0.05 ms | 0.23 ms | 0.71 ms | 100% | 35% | 19 MiB |
| 12,500 | Rust | 0.02 ms | 0.02 ms | 0.06 ms | 0.10 ms | 100% | 17% | 9 MiB |
| 12,500 | Native Image | 0.04 ms | 0.11 ms | 0.22 ms | 0.57 ms | 100% | 61% | 38 MiB |
| 12,500 | Native Image (Oracle) | 0.03 ms | 0.08 ms | 0.17 ms | 0.75 ms | 100% | 55% | 42 MiB |
| 12,500 | Native Image (Oracle+PGO) | 0.03 ms | 0.07 ms | 0.14 ms | 0.79 ms | 100% | 52% | 35 MiB |
| 12,500 | OpenJDK | 0.03 ms | 0.07 ms | 0.13 ms | 0.38 ms | 100% | 50% | 86 MiB |
| 12,500 | OpenJDK (-Xmx100m) | 0.03 ms | 0.07 ms | 0.13 ms | 0.57 ms | 100% | 50% | 99 MiB |
| 20,000 | brolga | 0.03 ms | 0.23 ms | 0.74 ms | 0.85 ms | 100% | 53% | 21 MiB |
| 20,000 | Go | 0.03 ms | 0.09 ms | 0.85 ms | 1.45 ms | 100% | 54% | 19 MiB |
| 20,000 | Rust | 0.02 ms | 0.02 ms | 0.04 ms | 0.07 ms | 100% | 26% | 9 MiB |
| 20,000 | Native Image | 0.10 ms | 0.27 ms | 0.58 ms | 1.70 ms | 100% | 87% | 39 MiB |
| 20,000 | Native Image (Oracle) | 0.06 ms | 0.14 ms | 0.32 ms | 0.66 ms | 100% | 78% | 42 MiB |
| 20,000 | Native Image (Oracle+PGO) | 0.05 ms | 0.11 ms | 0.24 ms | 0.53 ms | 100% | 74% | 35 MiB |
| 20,000 | OpenJDK | 0.04 ms | 0.10 ms | 0.20 ms | 0.57 ms | 100% | 71% | 86 MiB |
| 20,000 | OpenJDK (-Xmx100m) | 0.04 ms | 0.10 ms | 0.20 ms | 0.75 ms | 100% | 71% | 99 MiB |
| 27,500 | brolga | 0.05 ms | 0.55 ms | 0.85 ms | 1.01 ms | 100% | 73% | 21 MiB |
| 27,500 | Go | 0.04 ms | 0.45 ms | 1.47 ms | 1.99 ms | 100% | 70% | 19 MiB |
| 27,500 | Rust | 0.02 ms | 0.03 ms | 0.05 ms | 0.07 ms | 100% | 35% | 9 MiB |
| 27,500 | Native Image | 14 ms | 36 ms | 78 ms | 95 ms | 100% | 100% | 39 MiB |
| 27,500 | Native Image (Oracle) | 0.17 ms | 0.50 ms | 0.98 ms | 1.65 ms | 100% | 96% | 42 MiB |
| 27,500 | Native Image (Oracle+PGO) | 0.09 ms | 0.25 ms | 0.55 ms | 1.32 ms | 100% | 91% | 35 MiB |
| 27,500 | OpenJDK | 0.07 ms | 0.20 ms | 0.38 ms | 0.95 ms | 100% | 88% | 86 MiB |
| 27,500 | OpenJDK (-Xmx100m) | 0.07 ms | 0.19 ms | 0.37 ms | 1.00 ms | 100% | 88% | 99 MiB |
| 35,000 | brolga | 0.24 ms | 0.85 ms | 1.45 ms | 2.30 ms | 100% | 91% | 21 MiB |
| 35,000 | Go | 0.07 ms | 1.13 ms | 2.31 ms | 43 ms | 100% | 85% | 19 MiB |
| 35,000 | Rust | 0.02 ms | 0.03 ms | 0.05 ms | 0.35 ms | 100% | 44% | 9 MiB |
| 35,000 | Native Image | 6.4 s | 11.5 s | 12.6 s | 12.8 s | 79% | 100% | 39 MiB |
| 35,000 | Native Image (Oracle) | 1.5 s | 2.8 s | 3.0 s | 3.1 s | 95% | 100% | 43 MiB |
| 35,000 | Native Image (Oracle+PGO) | 2.58 ms | 4.05 ms | 6.23 ms | 9.10 ms | 100% | 100% | 36 MiB |
| 35,000 | OpenJDK | 0.93 ms | 2.34 ms | 3.51 ms | 8.06 ms | 100% | 100% | 86 MiB |
| 35,000 | OpenJDK (-Xmx100m) | 0.68 ms | 1.74 ms | 3.11 ms | 8.37 ms | 100% | 99% | 99 MiB |

OpenJDK's slowest requests all fall in the first minute, while it warms up on the one core.

## Four cores

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="../../../docs/performance/http-response-four-dark.svg">
  <img alt="End-to-end latency on four cores as requests rise from 10,000 to 130,000 a second." src="../../../docs/performance/http-response-four-light.svg">
</picture>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="../../../docs/performance/http-memory-four-dark.svg">
  <img alt="Memory on four cores during the same five minutes." src="../../../docs/performance/http-memory-four-light.svg">
</picture>

| Requests/s | Server | p50 | p90 | p99 | p99.9 | Answered | CPU | Peak memory |
| ---: | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 10,000 | brolga | 0.03 ms | 0.07 ms | 0.67 ms | 0.76 ms | 100% | 28% | 20 MiB |
| 10,000 | Native Image | 0.04 ms | 0.08 ms | 0.14 ms | 2.46 ms | 100% | 53% | 71 MiB |
| 10,000 | Native Image (Oracle) | 0.03 ms | 0.07 ms | 0.13 ms | 1.26 ms | 100% | 49% | 75 MiB |
| 10,000 | Native Image (Oracle+PGO) | 0.03 ms | 0.07 ms | 0.12 ms | 0.40 ms | 100% | 44% | 68 MiB |
| 10,000 | OpenJDK | 0.03 ms | 0.07 ms | 0.16 ms | 81 ms | 100% | 48% | 123 MiB |
| 10,000 | OpenJDK (-Xmx100m) | 0.03 ms | 0.07 ms | 0.16 ms | 84 ms | 100% | 49% | 120 MiB |
| 25,000 | brolga | 0.04 ms | 0.41 ms | 0.78 ms | 0.91 ms | 100% | 63% | 21 MiB |
| 25,000 | Native Image | 0.03 ms | 0.04 ms | 0.11 ms | 0.36 ms | 100% | 110% | 39 MiB |
| 25,000 | Native Image (Oracle) | 0.03 ms | 0.04 ms | 0.09 ms | 0.33 ms | 100% | 97% | 42 MiB |
| 25,000 | Native Image (Oracle+PGO) | 0.03 ms | 0.03 ms | 0.08 ms | 0.29 ms | 100% | 87% | 35 MiB |
| 25,000 | OpenJDK | 0.03 ms | 0.03 ms | 0.07 ms | 0.47 ms | 100% | 86% | 132 MiB |
| 25,000 | OpenJDK (-Xmx100m) | 0.03 ms | 0.03 ms | 0.10 ms | 0.63 ms | 100% | 86% | 121 MiB |
| 50,000 | brolga | 5.3 s | 9.6 s | 10.6 s | 10.7 s | 100% | 100% | 22 MiB |
| 50,000 | Native Image | 0.04 ms | 0.05 ms | 0.28 ms | 0.48 ms | 100% | 202% | 41 MiB |
| 50,000 | Native Image (Oracle) | 0.03 ms | 0.04 ms | 0.23 ms | 0.42 ms | 100% | 176% | 45 MiB |
| 50,000 | Native Image (Oracle+PGO) | 0.03 ms | 0.03 ms | 0.17 ms | 0.34 ms | 100% | 163% | 38 MiB |
| 50,000 | OpenJDK | 0.03 ms | 0.03 ms | 0.14 ms | 0.71 ms | 100% | 156% | 155 MiB |
| 50,000 | OpenJDK (-Xmx100m) | 0.03 ms | 0.03 ms | 0.30 ms | 0.74 ms | 100% | 157% | 123 MiB |
| 90,000 | brolga | 39.7 s | 62.8 s | 68.0 s | 68.5 s | 86% | 100% | 22 MiB |
| 90,000 | Native Image | 0.05 ms | 0.12 ms | 0.73 ms | 6.37 ms | 100% | 314% | 59 MiB |
| 90,000 | Native Image (Oracle) | 0.03 ms | 0.07 ms | 0.42 ms | 2.90 ms | 100% | 286% | 62 MiB |
| 90,000 | Native Image (Oracle+PGO) | 0.03 ms | 0.05 ms | 0.27 ms | 0.46 ms | 100% | 268% | 54 MiB |
| 90,000 | OpenJDK | 0.03 ms | 0.04 ms | 0.35 ms | 0.95 ms | 100% | 255% | 172 MiB |
| 90,000 | OpenJDK (-Xmx100m) | 0.03 ms | 0.05 ms | 0.59 ms | 1.04 ms | 100% | 255% | 130 MiB |
| 130,000 | brolga | none | none | none | none | 0% | 100% | 22 MiB |
| 130,000 | Native Image | 2.4 s | 4.8 s | 5.3 s | 5.4 s | 91% | 359% | 71 MiB |
| 130,000 | Native Image (Oracle) | 0.07 ms | 0.40 ms | 7.07 ms | 15 ms | 100% | 350% | 81 MiB |
| 130,000 | Native Image (Oracle+PGO) | 0.04 ms | 0.16 ms | 2.34 ms | 9.31 ms | 100% | 335% | 70 MiB |
| 130,000 | OpenJDK | 0.04 ms | 0.23 ms | 2.17 ms | 7.06 ms | 100% | 322% | 190 MiB |
| 130,000 | OpenJDK (-Xmx100m) | 0.04 ms | 0.30 ms | 1.73 ms | 7.22 ms | 100% | 322% | 139 MiB |

brolga runs Java on one core at a time, so it falls behind above about 41,000 requests a second with four cores, too ([parallel threads](https://github.com/brolgac/brolga/milestone/16) are planned for 0.7).

A line in a response chart ends where the server didn't catch up before the ramp was over.

## Run it again

```sh
cargo build --release -p brolgac -p brolga-rt
cd tests/benchmarks/http-server
NATIVE_IMAGE=<container image> ./build.sh <target>/release/brolgac <JDK 25> <dir>
./ramp.py <dir> <JDK 25> brolgac 0 60 5000,12500,20000,27500,35000 one-brolgac
./ramp.py <dir> <JDK 25> brolgac 0 5 0,0,0,0 limit
./within.py <dir> <JDK 25> brolgac 0 41385 within
./reduce.py <dir>/runs ramps.json one-brolgac
python3 ../../../docs/performance/http_charts.py results.json ../../../docs/performance
```

A rate of 0 sends as fast as the connections allow. `results.json` holds the output of `reduce.py` as `ramps`, the maximum throughput as `limits`, and the throughput with a p99 under 10 ms as `within`.
