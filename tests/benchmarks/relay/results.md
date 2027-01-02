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

# With a virtual thread per connection (#107)

Measured 2026-12-27 on an i9-13900HX, in queue jobs with the machine to themselves.

- Relay pinned to CPU 2, the JVM upstream to CPUs 4 and 6, the JVM load client to CPUs 8-15 (`taskset`).
- OpenJDK 25.0.5.1 with no flags, its heap, collector and JIT sharing the relay's one CPU.
- Load: `LoadClient.java`, warmed for 12 s against a compiled blocking relay; 12 s of the measured relay skipped, then 3 s counted. Median of 3 rounds, each on a new relay. Every reply had CRC-32 2466305119.

```sh
python3 tests/benchmarks/relay/run.py --brolgac <target>/release/brolgac --work <dir> --seconds 3 --warmup 12 --per-connection 100
```

Start to first answer, median of 20: compiled blocking 2.3 ms (2.0-3.1), compiled virtual 2.3 ms (2.1-2.4), JVM virtual 92.2 ms (88.5-95.9).
Binaries: 2.4 MB blocking, 2.5 MB virtual.

**100 requests per connection**

| Connections | Relay | req/s after warm-up (range) | p50 ms | p99.9 ms | req/s first second | Peak MiB |
|---|---|---|---|---|---|---|
| 1 | compiled, blocking | 6,886 (6,825–6,921) | 0.140 | 0.252 | 6,851 | 7 |
| 1 | compiled, virtual | 6,878 (6,829–6,883) | 0.140 | 0.271 | 6,803 | 7 |
| 1 | JVM, virtual | 8,308 (8,206–8,449) | 0.116 | 0.343 | 1,077 | 213 |
| 64 | compiled, blocking | 6,689 (6,675–6,699) | 0.141 | 945 | 6,617 | 7 |
| 64 | compiled, virtual | 6,991 (6,986–7,042) | 9.1 | 17.3 | 7,102 | 12 |
| 64 | JVM, virtual | 10,472 (10,345–10,661) | 5.7 | 26.1 | 2,049 | 243 |
| 1,000 | compiled, blocking | 6,730 (6,672–6,769) | 0.141 | 14,648 | 6,635 | 7 |
| 1,000 | compiled, virtual | 5,943 (5,932–5,945) | 168 | 183 | 5,589 | 88 |
| 1,000 | JVM, virtual | 8,573 (8,406–8,622) | 105 | 385 | 1,415 | 385 |

Reading the figures:

- Once warm, the JVM serves 1.2 times as many requests with one connection, 1.5 times with 64 and 1.4 times with 1,000. In the first second the compiled relay serves 6.3, 3.5 and 3.9 times as many.
- The blocking relay with more than one connection serves one to its end while the others wait. Its p50 is that of the served connection, and p99.9 is the queue (and cannot count what was still waiting when the window ended).
- p50 and p99.9 are over the requests that completed in the 3 s window. They are not the worst of any fixed number of requests.

# With one thread and a `Selector` (#106)

Measured 2027-01-01 on one performance core of an Intel Core i9-13900HX on Linux x86-64, with the machine to the benchmark alone.

- Relay pinned to CPU 2, the JVM upstream to CPUs 4 and 6, the JVM load client to CPUs 8-15 (`taskset`).
- OpenJDK 25 with no flags, its heap, collector and JIT sharing the relay's one CPU.
- 12 s of the load skipped, then 5 s counted. Median of 3 rounds, each on a new relay. Every reply had CRC-32 2466305119.
- The load client is new since the sections above, so their figures can't be compared with these.

```sh
python3 tests/benchmarks/relay/run.py --brolgac <target>/release/brolgac --work <dir> --warmup 12 --seconds 5
```

**In short**

- Under load, the compiled relay with a selector serves 4% to 38% more requests than the one with virtual threads.
- With 10,000 silent connections it needs 5.9 KiB for each, and the one with virtual threads 25.0 KiB.
- Once warm, the selector relay on OpenJDK serves 1.1 to 1.7 times as many requests as the compiled one. In its first second it serves 2% to 32% as many.

## Start and size

| | Blocking | Virtual threads | Selector |
|---|---|---|---|
| Compiled, start to first answer (median of 20) | 2.3 ms | 2.4 ms | 2.1 ms |
| JVM, start to first answer (median of 20) | | 96.7 ms | 69.7 ms |
| Compiled, file | 2.2 MB | 2.3 MB | 2.5 MB |

## 100 requests per connection

| Connections | Relay | req/s (range) | p50 ms | p90 ms | p99.9 ms | Max ms | req/s first second | Peak MiB |
|---|---|---|---|---|---|---|---|---|
| 1 | compiled, blocking | 6,674 (6,657–6,720) | 0.144 | 0.163 | 0.228 | 0.721 | 6,528 | 6 |
| 1 | compiled, virtual | 6,602 (6,554–6,619) | 0.145 | 0.164 | 0.272 | 1.35 | 6,347 | 6 |
| 1 | compiled, selector | 6,940 (6,874–6,993) | 0.142 | 0.147 | 0.267 | 2.32 | 6,783 | 6 |
| 1 | JVM, virtual | 8,121 (8,010–8,230) | 0.120 | 0.124 | 0.297 | 3.11 | 923 | 214 |
| 1 | JVM, selector | 8,970 (8,952–9,173) | 0.108 | 0.113 | 0.245 | 3.45 | 1,536 | 199 |
| 64 | compiled, blocking | 6,609 (6,591–6,638) | 0.146 | 0.164 | 968 | 969 | 6,555 | 6 |
| 64 | compiled, virtual | 7,193 (7,141–7,265) | 8.8 | 9.0 | 16.9 | 17.8 | 7,222 | 12 |
| 64 | compiled, selector | 7,501 (7,446–7,530) | 8.5 | 8.6 | 15.6 | 20.2 | 7,603 | 9 |
| 64 | JVM, virtual | 10,288 (10,177–10,493) | 5.9 | 7.2 | 29.5 | 32.4 | 2,047 | 238 |
| 64 | JVM, selector | 12,312 (12,267–12,449) | 5.1 | 5.4 | 10.8 | 15.1 | 2,445 | 207 |
| 1,000 | compiled, blocking | 6,660 (6,633–6,661) | 0.145 | 0.163 | 15,032 | 15,039 | 6,280 | 6 |
| 1,000 | compiled, virtual | 6,075 (6,068–6,096) | 162 | 168 | 271 | 285 | 5,849 | 112 |
| 1,000 | compiled, selector | 6,877 (6,875–6,946) | 144 | 145 | 295 | 315 | 6,771 | 52 |
| 1,000 | JVM, virtual | 8,921 (8,605–9,037) | 105 | 114 | 388 | 492 | 1,426 | 398 |
| 1,000 | JVM, selector | 11,343 (11,233–11,484) | 88 | 89 | 98 | 107 | 968 | 257 |
| 10,000 | compiled, virtual | 5,646 (5,586–5,681) | 1,759 | 1,793 | 2,138 | 2,224 | 3,653 | 825 |
| 10,000 | compiled, selector | 6,100 (6,075–6,125) | 1,630 | 1,650 | 1,654 | 1,654 | 4,179 | 446 |
| 10,000 | JVM, virtual | 9,192 (8,985–9,319) | 1,025 | 1,056 | 1,314 | 1,413 | 606 | 1,018 |
| 10,000 | JVM, selector | 10,288 (10,056–10,309) | 985 | 1,005 | 1,080 | 1,083 | 93 | 507 |

## 1 request per connection

| Connections | Relay | req/s (range) | p50 ms | p90 ms | p99.9 ms | Max ms | req/s first second | Peak MiB |
|---|---|---|---|---|---|---|---|---|
| 1 | compiled, blocking | 5,929 (5,924–6,014) | 0.157 | 0.176 | 0.280 | 1.74 | 5,742 | 6 |
| 1 | compiled, virtual | 4,681 (4,660–4,699) | 0.201 | 0.225 | 0.533 | 1.57 | 4,694 | 7 |
| 1 | compiled, selector | 4,938 (4,897–4,981) | 0.193 | 0.208 | 0.520 | 1.69 | 4,930 | 6 |
| 1 | JVM, virtual | 5,306 (5,293–5,324) | 0.178 | 0.191 | 0.478 | 3.18 | 820 | 214 |
| 1 | JVM, selector | 5,841 (5,830–5,909) | 0.161 | 0.173 | 0.519 | 1.78 | 1,104 | 207 |
| 64 | compiled, blocking | 6,194 (6,189–6,216) | 10.3 | 10.4 | 11.2 | 11.3 | 6,173 | 6 |
| 64 | compiled, virtual | 5,535 (5,518–5,535) | 11.6 | 11.8 | 13.5 | 14.8 | 5,441 | 13 |
| 64 | compiled, selector | 5,879 (5,872–5,974) | 10.7 | 12.8 | 15.8 | 17.7 | 5,941 | 10 |
| 64 | JVM, virtual | 7,346 (7,262–7,448) | 8.6 | 9.1 | 18.6 | 21.8 | 1,236 | 219 |
| 64 | JVM, selector | 8,570 (8,306–8,660) | 7.4 | 8.9 | 14.5 | 22.1 | 1,782 | 209 |
| 1,000 | compiled, blocking | 6,167 (6,124–6,170) | 162 | 164 | 171 | 172 | 5,936 | 6 |
| 1,000 | compiled, virtual | 4,541 (4,425–4,549) | 219 | 231 | 277 | 367 | 4,350 | 147 |
| 1,000 | compiled, selector | 5,227 (5,226–5,260) | 190 | 214 | 279 | 292 | 5,249 | 59 |
| 1,000 | JVM, virtual | 6,167 (6,114–6,195) | 162 | 170 | 177 | 177 | 1,021 | 3,355 |
| 1,000 | JVM, selector | 7,000 (6,975–7,072) | 139 | 191 | 244 | 252 | 862 | 2,001 |
| 10,000 | compiled, virtual | 3,094 (2,815–3,552) | 2,890 | 3,877 | 4,920 | 5,047 | 3,130 | 1,035 |
| 10,000 | compiled, selector | 4,255 (4,058–4,260) | 2,261 | 3,390 | 4,421 | 4,430 | 3,805 | 416 |
| 10,000 | JVM, virtual | 4,297 (4,228–4,580) | 1,799 | 4,345 | 5,100 | 5,123 | 49 | 3,202 |
| 10,000 | JVM, selector | 4,845 (4,664–4,860) | 1,696 | 3,390 | 4,625 | 4,706 | 100 | 1,850 |

Reading the figures:

- The load client never pauses, so a request waits for all those before it. With many connections the median is that queue.
- p50 to the maximum are over the requests that ended in the 5 s. Requests that still waited aren't counted.
- With 10,000 connections the blocking relay isn't measured. All but one wait, more than the system's queue of 4,096 holds, and the system resets the rest.
- The JVM sizes its heap by the machine's 30 GiB. A smaller `-Xmx` would lower its peak memory.

## 10,000 silent connections and one busy client

| Relay | KiB for each silent connection | req/s | p50 ms | p99.9 ms | Max ms |
|---|---|---|---|---|---|
| compiled, virtual | 25.0 | 4,931 | 0.162 | 21.0 | 22.4 |
| compiled, selector | 5.9 | 4,202 | 0.172 | 3.18 | 3.78 |
| JVM, virtual | 26.7 | 8,183 | 0.121 | 0.295 | 1.74 |
| JVM, selector | 5.0 | 9,158 | 0.108 | 0.229 | 1.43 |

Memory is the growth of the resident memory, read one second after the last connection was accepted.

## A `SocketChannel` against a `Socket`

One client sends a message and waits for its echo, in blocking mode, on one connection.

| Message | | Socket, round trips/s | SocketChannel, round trips/s | Socket, p99.9 ms | SocketChannel, p99.9 ms |
|---|---|---|---|---|---|
| 64 B | compiled | 100,350 | 99,684 | 0.012 | 0.013 |
| 64 B | JVM | 109,459 | 108,761 | 0.011 | 0.013 |
| 1 MiB | compiled | 3,195 | 3,213 | 0.311 | 0.309 |
| 1 MiB | JVM | 2,602 | 2,718 | 0.478 | 0.910 |
