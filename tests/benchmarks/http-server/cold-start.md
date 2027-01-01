# Starting the HTTP server

How long the shop takes from its start to its first answer, and how much memory it needs then. Measured on 2026-12-31 in one session on an Intel Core i9-13900HX, with the machine to the benchmark alone. [results.md](results.md) has the same server under load.

## Results

One core:

| Server | First answer | Memory after it | Memory after 1,000 more | File size |
| --- | ---: | ---: | ---: | ---: |
| brolga | 3.9 ms (3.9–4.0) | 11.4 MiB | 18.3 MiB | 3.1 MB |
| brolga 0.3.0 | 4.1 ms (4.0–4.2) | 10.7 MiB | 16.3 MiB | 3.1 MB |
| Native Image | 5.6 ms (5.5–5.7) | 16.2 MiB | 36.2 MiB | 13.7 MB |
| OpenJDK with an AOT cache | 141 ms (137–145) | 54.2 MiB | 65.8 MiB | needs a JDK, and a cache of 17.0 MB |
| OpenJDK | 190 ms (185–197) | 60.1 MiB | 69.7 MiB | needs a JDK |

Four cores:

| Server | First answer | Memory after it | Memory after 1,000 more |
| --- | ---: | ---: | ---: |
| brolga | 4.4 ms (4.0–4.6) | 11.4 MiB | 18.3 MiB |
| brolga 0.3.0 | 4.6 ms (4.5–4.8) | 10.6 MiB | 16.3 MiB |
| Native Image | 6.2 ms (5.9–6.4) | 16.2 MiB | 36.2 MiB |
| OpenJDK with an AOT cache | 66.8 ms (64.2–71.3) | 55.7 MiB | 79.8 MiB |
| OpenJDK | 95.7 ms (93.4–97.7) | 61.5 MiB | 83.1 MiB |

Each number is the median of 30 starts, with the 10th and 90th percentiles in brackets.

Memory still grows a little after that. In the five-minute runs of results.md, a brolga from shortly before 0.3 peaked at 21 MiB.

## The first 1,000 requests

One client sends 1,000 requests after the first, each as soon as the last one is answered. These are the times of all 30,000 requests together.

| Server on one core | Mean | p50 | p90 | p99 | Slowest |
| --- | ---: | ---: | ---: | ---: | ---: |
| brolga | 0.03 ms | 0.02 ms | 0.02 ms | 0.04 ms | 0.68 ms |
| brolga 0.3.0 | 0.03 ms | 0.02 ms | 0.03 ms | 0.04 ms | 0.67 ms |
| Native Image | 0.05 ms | 0.04 ms | 0.06 ms | 0.06 ms | 0.09 ms |
| OpenJDK with an AOT cache | 0.38 ms | 0.07 ms | 0.96 ms | 4.51 ms | 15.7 ms |
| OpenJDK | 0.52 ms | 0.20 ms | 1.14 ms | 3.93 ms | 15.0 ms |

| Server on four cores | Mean | p50 | p90 | p99 | Slowest |
| --- | ---: | ---: | ---: | ---: | ---: |
| brolga | 0.03 ms | 0.02 ms | 0.03 ms | 0.04 ms | 1.00 ms |
| brolga 0.3.0 | 0.03 ms | 0.02 ms | 0.03 ms | 0.05 ms | 0.93 ms |
| Native Image | 0.04 ms | 0.03 ms | 0.04 ms | 0.05 ms | 0.31 ms |
| OpenJDK with an AOT cache | 0.13 ms | 0.04 ms | 0.28 ms | 1.07 ms | 8.79 ms |
| OpenJDK | 0.19 ms | 0.13 ms | 0.31 ms | 1.03 ms | 4.97 ms |

- Native Image's slowest request is faster than brolga's.
- OpenJDK is still warming up here. Once it's warm, it answers about as fast as brolga, as results.md shows.

## When something goes wrong

What a client saw of the servers, on one core:

| What happens | brolga | Native Image | OpenJDK |
| --- | --- | --- | --- |
| The handler throws an exception | The connection closes without an answer | the same | the same |
| No handler fits the path | 404 | the same | the same |
| The bytes aren't a request | 400 | the same | the same |
| 100 clients leave without reading their answer | The next request is answered | the same | the same |
| A client stalls in the middle of its request | Other clients are answered. The stalled connection closes after 30 s | Other clients are answered. The connection was still open after 45 s, when the test ended | as Native Image |
| `SIGTERM` with two connections open | Ends after 1 ms with exit code 143 | Ends after 5 ms with exit code 143 | Ends after 319 ms with exit code 143 |

- brolga's limit of 30 seconds is one of several that the [page of differences](../../../docs/jdk-differences.md) lists. OpenJDK has settings for such limits, and they're off by default.
- After the handler's exception, brolga printed a stack trace and the other two printed nothing (#1269).

## What was measured

- **The server** is `Shop.java`, as in results.md. Before it opens its port, it fills a map with 20,000 products. That's part of every start.
- **The first answer** is complete when the client has all of its 1.7 KB. The clock starts just before the server's process does. The client, `cold.rs`, runs in the same container, so the time Docker takes isn't included.
- **Memory** is the resident memory of the server's process (`VmRSS`).
- **The same answers:** before anything was timed, all five servers gave the same 1,000 answers, byte for byte apart from the `Date` header.
- **Order:** three rounds. In each, every server starts 11 times in a row, and the first start isn't counted.

## What was not measured

- **A real serverless platform.** What it does before it starts the program, and the network between it and a client, can take much longer than the times here.
- **A start from a disk that hasn't been read yet.** All files were in memory from the start before.
- **OpenJDK with other options,** such as a smaller heap.

## Versions and build options

| Server | Version | Built with |
| --- | --- | --- |
| brolga | `main` at 9de5efb6 | no options |
| brolga 0.3.0 | the release's own archive | no options |
| OpenJDK | Temurin 25.0.5.1 | not built, started with `java -cp shop.jar Shop` |
| OpenJDK with an AOT cache | Temurin 25.0.5.1 | the same with `-XX:AOTCache=shop.aot`. The cache was written by a run with 3,000 requests |
| Native Image | GraalVM Community Edition 25.6.5.1 (JDK 25.0.5.1) | `--add-modules jdk.httpserver` |

Each server ran in a container with 2 GB of memory. One core is CPU 0, four are CPUs 0, 2, 4 and 6, and the client ran on CPU 8.

`build.sh` builds the servers and `cold.py` measures them.
