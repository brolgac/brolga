# Compression against the JDK

Independent encoders run the same prescribed inputs and settings on OpenJDK and on a compiled program. Each encoder checks input totals, output accounting, Adler-32, state and reset, and writes framed plaintext, dictionary and compressed bytes. OpenJDK reads every native stream; the compiled decoder reads both producers. Every decoded byte and remaining count must agree. Compressed bytes and lengths may differ.

Stream API contracts and exact gzip headers/trailers are checked by `tests/fixtures/DeflaterStreams.java`. ZIP headers retain separate byte comparisons. Native-only `DeflaterOverlap` checks the documented call-start input snapshot policy for overlapping ranges.

Run on a build host, through its job queue where required:

```sh
BROLGAC=/path/to/brolgac DEFLATE_JAVA_OPTS=-Xmx512m bash tests/deflate-compare/run.sh WORKDIR MODE [ARGS]
```

| Mode | Coverage |
| --- | --- |
| `matrix PART PARTS` | Every level, strategy, wrapping and dictionary choice over `../inflate-compare/Inputs.java` and window/block edges, whole inputs, pieces, flushes, parameter changes and reset. Also partitions `tail`; part zero runs `reframe`. `matrix 0 1` covers everything. |
| `tail PART PARTS` | Stored prefixes followed by compression at levels 1/3/6/9, checking history across window and piece boundaries. |
| `reframe` | A shared heap buffer refilled and rebound without another `setInput`. |
| `random MINUTES [SEED]` | Consecutive seeded call tapes in identical batches. Tiny output, flushes, deferred settings, arrays/read-only heap buffers, dictionaries, unfinished predecessor/reset, finish/reset/end, exceptions and messages. Four fixed generous-buffer calls establish size-independent observation points. |
| `case SEED` | One seeded tape again. |
| `huge` | A streaming 2100 MiB input, including 32-bit total wraparound. |

The random tape never selects a call from an encoder's return value. State observations compare `finished`, `needsInput`, `getBytesRead` and `getAdler` after fixed barriers and at stream end. Output totals are checked against each encoder's own actual bytes. Exceptions dependent on partially drained compressed output are covered by independent invariant checks and the explicit parameter-transition fixture rather than compared at an arbitrary matching call number.

`faults.py EMPTY_WORKDIR` copies the working tree, plants five native-boundary mistakes independently, and requires a test execution failure for each; compiler failures do not count. Run it through the job queue. `speed/` holds the optional older standalone throughput driver.

`java_faults.py EMPTY_WORKDIR` compiles copied libraries with eight Java coordination mistakes
(dictionary offsets/history, final-block draining, a duplicate flush, a lost level change, a
parameter change delayed by full output, and each long-loop turn). The regular boundary and
scheduling fixtures must detect each during execution. `DeflaterLongTurns` uses a disjoint-buffer
JVM control for the overlapping snapshot operation, and observes a peer after the first copied
piece but before the last. Its large copy runs without per-allocation collection stress; reuse
and the actual native arrays have separate collection/poisoning checks.

`round4_faults.py EMPTY_WORKDIR REINDEX` uses the index writer produced by `java_faults.py`.
It detects shared-resource lifetime errors, a lock retained across callbacks, resetting an
unfinished stream, and a scheduling boundary inside a bounded step. It also compiles
`ReuseSlot.java` against our library: identity checks pass with reuse enabled and must fail
when reuse is disabled. This internal policy check is native-only and adds no public API.
The random runner previously reset only completed streams; each tape now has a varied
unfinished predecessor, and records and cross-decodes its successor as well.


`round5_faults.py EMPTY_WORKDIR REINDEX` checks full requested stream buffers and the
compression commit boundary. Its property control must pass on the JVM and native code;
restoring the 512-byte cap, removing a stream entry barrier, removing a compression monitor
scope, or dropping the input bound must each fail during execution. Compilation failures do
not count. `DeflaterWriteBuffers` checks write sizes independently of compressed lengths and
validates complete payloads; `DeflaterStreamTurns` checks gzip/ZIP checksums when finish is
requested during internal compression turns.
