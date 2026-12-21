# Test Corpus Candidates

Researched 2026-12-03 by reading each repository (GitHub API, salsa.debian.org API, downloaded tarballs). Nothing was compiled. "Verified" means seen in the repository or its docs.

## Purpose

A body of open-source Java programs, of increasing difficulty, that the compiler did not grow up on. It measures how much Java the compiler supports and catches fitting to the private gateway.

## Requirements for a corpus program

- A `public static void main`, or a small driver we can write.
- Deterministic output, or self-checking with failure signalled by an exception.
- A licence that at least permits fetching and running. Sources are fetched at pinned commits and never copied into this repo.

## Chosen tiers

| Tier | Source | Location | Licence | Size |
| --- | --- | --- | --- | --- |
| Easy | Avian tests | github.com/ReadyTalk/avian `test/` | ISC | 12 vetted files of 86 |
| Easy | Benchmarks Game | salsa.debian.org/benchmarksgame-team/archive-alioth-benchmarksgame `contributed-source-code/benchmarksgame/<problem>` | BSD-3-Clause | `nbody`, `spectralnorm`, `fannkuchredux` |
| Medium | are-we-fast-yet | github.com/smarr/are-we-fast-yet `benchmarks/Java/src` | Mostly MIT | 14 benchmarks, 79 files, about 6.7k lines |
| Medium | J2CL integration tests | github.com/google/j2cl `transpiler/javatests/com/google/j2cl/integration/java/<name>/Main.java` | Apache-2.0 | About 125 usable of 210 |
| Hard | commonmark-java core | github.com/commonmark/commonmark-java `commonmark/` | BSD-2-Clause | 135 files |
| Hard | minimal-json | github.com/ralfstx/minimal-json | MIT | 37 files, about 6k lines |
| Hard | exp4j | github.com/fasseg/exp4j | Apache-2.0 | 19 files, about 2k lines |

## Notes per source

### Avian `test/`

- Dormant since 2020-10-27. Pinned at `0871979b298add320ca63f65060acb7532c8a0dd`.
- Plain `main` classes that check themselves with `expect(...)` and throw on failure. Most print little, so compare exit codes as well as stdout.
- Vetted and read in full: `Integers`, `Longs`, `Floats`, `Strings`, `Collections`, `Tree`, `Enums`, `Exceptions`, `Switch`, `Initializers`, `StringBuilderTest`, `FormatStrings`. They use `java.lang`, `java.util`, in-memory `java.io` streams, `java.nio` buffers, `java.text.MessageFormat`, and `System.getProperty("line.separator")`.
- Dropped: `Subroutine` needs Avian's internal `avian.*` classes and a custom class loader.
- Do not run unread: `Threads`, `Sockets`, `Datagrams`, `Files`, `FileOutput`, `Processes`, `JNI`, `Reflection`, `Proxies`, `Serialize`, `Zip`, `DefineClass`, `InvokeDynamic`, `UrlTest`, and `extra/*`.

### Benchmarks Game

- The current repo (`benchmarksgame`, `bencher/programs`) holds Java for only three problems. The archive repo has the full set with 2 to 7 Java variants per problem.
- Every program takes N as `args[0]` and prints deterministic output through `DecimalFormat` or `printf`.
- Files are named like `nbody.java-2.java` and must be renamed to match the class.
- The fast variants use threads and `AtomicInteger`. `knucleotide` and `revcomp` read stdin. Use single-threaded variants.

### are-we-fast-yet

- Benchmarks: Richards, DeltaBlue, Havlak, CD, Json, Bounce, List, Mandelbrot, NBody, Permute, Queens, Sieve, Storage, Towers.
- No `main` per benchmark. `Harness.main` takes a class name and prints timings from `System.nanoTime`, so output is not deterministic. Write a driver that calls `new Richards().benchmark()` and prints the result. Each benchmark verifies its own result and uses a fixed-seed `som.Random`.
- Almost no JDK use: the only imports are `Arrays`, `Comparator`, `Supplier`. It ships its own `som.Vector`, `Dictionary`, `Set`. So it tests the compiler, class model and GC, not the class library.
- Java 8 level, with lambdas and a string switch.
- Licence: most files are MIT. NBody and Mandelbrot are BSD-3. Richards and DeltaBlue derive from Sun Labs code whose terms are only linked through web.archive.org. Fetching avoids the question.

### J2CL integration tests

- Each test is `public static void main(String...)` and checks itself through `Asserts`. Output is essentially empty.
- The widest language coverage found: lambdas, enums, `switchpatterns`, `recordclass`, `trywithresource`, `staticinitorder`, `innerclassinitorder`, `casts`, `varargs`, `longoperations`, `finallyblock`, `labeledstatement`, bridge methods.
- About 40% of the directories are JS-interop or Wasm specific and must be dropped.
- The shared `testing/Asserts.java` imports `jsinterop.annotations.JsFunction` and `javaemul...DoNotAutobox`, calls `TestUtils.isJvm()`, and calls `getClass().getCanonicalName()`. It needs stub annotation classes or a rewritten `Asserts`.

### Hard tier libraries

| Library | Runtime dependencies | JDK surface | Obstacle |
| --- | --- | --- | --- |
| commonmark-java core | None | `java.util`, `java.util.regex` (16 imports), `java.io`, `java.util.stream`, lambdas | Regex fidelity, `String` and `Character` Unicode behaviour |
| minimal-json | None | `java.io` `Reader`/`Writer`, `java.util`, one charset import | `Reader`/`Writer`, `StringWriter` |
| exp4j | None | Small | `Expression.evaluateAsync` uses `ExecutorService`. Strip that method |

Each needs a `main` that we write.

## Left out, with reasons

| Source | Reason |
| --- | --- |
| OpenJDK `jtreg` tests | GPL-2.0 with no Classpath exception on test files. Most need `/test/lib` or JVM flags. A rough filter found about 50 clean candidates in `test/hotspot/jtreg/compiler` (of 2317), about 150 in `test/jdk/java/lang` (of 1152), about 156 in `test/jdk/java/util` (of 934). Worth revisiting as a fetched corpus |
| TheAlgorithms/Java | MIT, 853 files, Java 21. Only 63 files have a `main`, and 23 of those read stdin. Tests are JUnit with AssertJ and Mockito. Needs a driver per class. A good later source of library breadth |
| jsoup | MIT, about 31k lines. Uses `ThreadLocal`, `WeakHashMap`, soft references, `java.net.http`, `javax.net.ssl`. A stretch target |
| JOlden (github.com/reprogrammer/jolden) | No licence file and no licence headers |
| TeaVM tests | JUnit bound to `@TeaVMTest` and TeaVM's own tooling |

## First baseline

Run 2026-12-03 with `scripts/corpus_run.sh`, compiler at `5c9d382`, Avian at `0871979`. 2 of 12 pass (`Enums`, `Switch`). The compiler stopped at the first gap in each of the others:

| Program | First gap |
| --- | --- |
| `Integers` | `Math.abs(I)I` |
| `Longs` | class `java/io/EOFException` |
| `Floats` | `multianewarray` instruction |
| `Strings` | class `java/io/InputStreamReader` |
| `Collections` | `Collections.sort(List)` |
| `Tree` | `TreeSet.iterator()` |
| `Exceptions`, `Initializers` | `Exception.printStackTrace()` |
| `StringBuilderTest` | `String.getChars(II[CI)V` |
| `FormatStrings` | `String.format(String, Object...)` |

## Not verified

- JOlden's licence, and the Richards and DeltaBlue terms.
- The `jtreg` candidate counts, which come from a text filter.
- Nothing beyond the 12 Avian files has been compiled with this compiler.
