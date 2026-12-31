# Decompression against the JDK

The JVM generates each case, including the compressed bytes, and runs it against
`java.util.zip`. It sends the calls and observations through a pipe to a compiled
`Replay`, which makes the same calls on brolga's classes. The generator alone chooses
the next call. Both processes must succeed and the receiver must see the end marker.

Each inflater call checks the result or exception, all nine getters and every byte of
the output buffer, including untouched bytes and output before a failure. A repeated
input array keeps its identity, and the trace records edits between calls. Stream calls
check the source's calls, protected state, exceptions, checksums and output buffers.
The receiver prints the case and command number of a mismatch. In random mode
the case number is the seed. Use `case` to replay it.

Build `brolgac` and `brolga-rt` in release mode first. Set `BROLGAC` to select a compiler.
Run them on a build host with Linux. The JDK on macOS uses Apple's zlib, which reports some errors differently.

```
bash tests/inflate-compare/run.sh WORKDIR MODE [ARGS]
```

| Mode | What it compares |
| --- | --- |
| `valid PART PARTS` | Well-formed zlib and raw streams over many inputs and settings, read whole and in pieces |
| `damaged PART PARTS` | The same streams with bytes changed, cut off or added |
| `damaged-gzip PART PARTS` | Damaged gzip streams through `GZIPInputStream` |
| `splits PART PARTS` | Every split of the input and of the output for small streams |
| `crafted SEED N` | N streams written bit by bit, from a seed |
| `members` | Gzip members one after another, and sources that fail |
| `random MINUTES [SEED]` | Random data and random call sequences for MINUTES minutes |
| `case SEED` | One case of `random` again, with its call history |
| `inputs DIR` | Writes the inputs that other compressors are given |
| `files INPUTDIR DIR...` | Streams from other compressors, against the JDK and against the inputs |

One difference is accepted. After a `skip` of more than 512 bytes meets damaged data, one
stream may read its source again where the other does not, because the JDK's `skip` inflates into
shorter arrays. `StreamTwin` says what still has to agree, and the receiver counts these calls.

`INFLATE_JAVA_OPTS` passes options to `java`. Each run uses one ordered pipe. Use separate work directories for concurrent partitions.

## Other scripts

| Path | What it does |
| --- | --- |
| `compressors/` | A container image and script that compress the inputs with zopfli, libdeflate, 7-Zip and Go |
| `mistakes.py` | Plants one mistake at a time and checks that a checked-in test fails |
| `speed/` | Times `Inflater` and `GZIPInputStream` on 100 MB files (`Gen`), and on 10 MB files of tiny blocks that each build their tables (`Hostile`) |
