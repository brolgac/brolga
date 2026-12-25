# The HTTP relay (#105)

Measured 2026-12-23 on an i9-13900HX (32 threads), with the machine to the benchmark alone.

```sh
cargo build --release -p brolgac -p brolga-rt
python3 tests/benchmarks/relay/run.py --brolgac <target>/release/brolgac --work <dir> --seconds 2 --warmup 3
```

## Setup

- Relay: `tests/fixtures/packages/relay/`, default optimized build, pinned to CPU 2 with `taskset`.
- JVM relay: OpenJDK 25.0.5.1, `taskset -c 2 java -cp <classes> relay.Relay <upstream port> <port file>`. No flags:
  default heap, collector and JIT, all of which share the one CPU.
- Upstream: the stub on the JVM, pinned to CPU 4. Load: `LoadClient.java` on the JVM, pinned to CPUs 8-15, warmed for
  3 s against a second, compiled relay before the measured one starts.
- Request `GET /many?min=4`: a 9 KB JSON body from upstream, filtered to a reply of 2,861 bytes in all.
- "First second" is the measured relay's first second under load. "Steady" is 2 s that start 3 s after the load does.
- Each figure is the median of 3 rounds, each on a new relay. Every reply of every run had CRC-32 2466305119.
- "Peak MiB" is the relay process's `VmHWM` after the run.

## Start and size

| | Compiled | JVM |
|---|---|---|
| Start to first answer, median of 20 | 2.8 ms (1.9 to 3.0) | 57.1 ms (54.7 to 59.7) |
| Files | 2,565,816 byte binary | 42,525 bytes of classes, plus a JDK |

## Load

The relay has one thread and serves one connection to its end before it accepts the next. More connections add no
throughput. They wait: a connection waits for all those ahead of it, so with `c` connections of `k` requests the first
request of a connection takes about `(c - 1) * k` request times. With `k` = 100 that is 1 request in 100, so the median
stays that of the connection being served and p99.9 is the queue. With `k` = 1 every request queues, and the median
is the queue. A client that keeps an idle connection open holds everyone for the idle limit.

The p99.9 of a first second cannot exceed about 1 s, and requests still waiting at a window's end are not counted.

### 100 requests per connection

| Connections | Relay | Window | req/s | p50 ms | p99.9 ms | Peak MiB |
|---|---|---|---|---|---|---|
| 1 | compiled | first second | 5,806 | 0.164 | 0.298 | 7 |
| 1 | compiled | steady | 5,812 | 0.164 | 0.316 | 7 |
| 1 | JVM | first second | 1,894 | 0.109 | 10.820 | 202 |
| 1 | JVM | steady | 9,505 | 0.102 | 0.598 | 202 |
| 16 | compiled | first second | 5,695 | 0.165 | 264.355 | 7 |
| 16 | compiled | steady | 5,716 | 0.165 | 265.343 | 7 |
| 16 | JVM | first second | 1,906 | 0.110 | 863.269 | 200 |
| 16 | JVM | steady | 9,328 | 0.102 | 165.339 | 200 |
| 120 | compiled | first second | 5,651 | 0.166 | 900.618 | 7 |
| 120 | compiled | steady | 5,717 | 0.165 | 2085.075 | 7 |
| 120 | JVM | first second | 1,903 | 0.110 | 959.233 | 200 |
| 120 | JVM | steady | 9,362 | 0.101 | 1446.546 | 200 |

### 1 request per connection

| Connections | Relay | Window | req/s | p50 ms | p99.9 ms | Peak MiB |
|---|---|---|---|---|---|---|
| 1 | compiled | first second | 5,428 | 0.173 | 0.508 | 7 |
| 1 | compiled | steady | 5,448 | 0.173 | 0.288 | 7 |
| 1 | JVM | first second | 1,657 | 0.121 | 9.224 | 202 |
| 1 | JVM | steady | 8,654 | 0.110 | 0.231 | 202 |
| 16 | compiled | first second | 5,132 | 3.102 | 3.547 | 7 |
| 16 | compiled | steady | 5,259 | 3.024 | 3.809 | 7 |
| 16 | JVM | first second | 1,602 | 3.110 | 81.032 | 195 |
| 16 | JVM | steady | 8,027 | 1.982 | 2.717 | 195 |
| 120 | compiled | first second | 4,798 | 24.802 | 27.300 | 7 |
| 120 | compiled | steady | 5,114 | 23.384 | 25.720 | 7 |
| 120 | JVM | first second | 1,437 | 53.355 | 257.604 | 191 |
| 120 | JVM | steady | 7,913 | 15.103 | 16.656 | 191 |
