# Class Library: Fork Candidates

Researched 2026-12-03 by shallow-cloning and reading each repository. Nothing was built or run, so every claim about behaviour is untested against OpenJDK 25. "V" means seen in the repository. "U" means not verified.

## Decision

Fork TeaVM's class library as the base (agreed 2026-12-03). Keep the classes our runtime implements directly (`Object`, `String`, `Class`, arrays, `Throwable`). Take the pure-Java bulk from the fork.

## Why not keep writing `jstdlib` by hand

The first outside corpus failed 10 of 12 programs, 9 of them on missing library methods as basic as `Math.abs(int)` and `Exception.printStackTrace()`. `java.base` has thousands of classes, and writing them on demand has no end.

## Comparison

| | TeaVM classlib | J2CL jre | Codename One JavaAPI | OpenJDK source, cherry-picked | Android libcore |
| --- | --- | --- | --- | --- | --- |
| Location | github.com/konsoletyper/teavm `classlib/` | github.com/google/j2cl `jre/java` | github.com/codenameone/CodenameOne `vm/JavaAPI` | github.com/openjdk/jdk `src/java.base` | AOSP `libcore` |
| Licence | Apache-2.0 (V). README forbids OpenJDK or (L)GPL-derived code. Parts are Harmony (Apache) and ThreeTen-BP (BSD-3) | Apache-2.0 (V) | GPLv2 + Classpath exception (V) | GPLv2 + Classpath exception (V) | `ojluni` GPLv2 + exception, `luni` Apache (V) |
| `.java` files | 892 under `java.*` | 378 | 459 | About 485 for the pure core, plus 66 stubs (U, regex-based closure) | 2161 |
| API level | About JDK 21 with gaps (has `SequencedCollection`, lacks `Math.clamp`) | Thin | Partial JDK 21 | Any | Mixed 8 to 21 |
| Own source level | Java 17 default (V) | U | 1.8 (V) | Current | U |
| `native` methods | 172 | 322, plus 157 `@JsMethod` | 212, bound to its C runtime | 537 in all of `java.base` | 678 |
| Fidelity to OpenJDK | Medium | Low | Medium | Exact | High, tied to ICU |
| Maintenance | Very active (2026-12-02) | Active | Active | Active | Active |

### File counts by package

| Package | TeaVM | J2CL | CN1 | OpenJDK mainline |
| --- | ---: | ---: | ---: | ---: |
| `java.lang` | 145 | 77 | 110 | 456 |
| `java.util` (with subpackages for TeaVM) | 484 | 157 | 223 | 370 |
| `java.util.function` | 43 | 43 | 43 | 44 |
| `java.util.stream` | 160 | 14 | 14 | 40 |
| `java.util.concurrent` | 28 | 24 | 53 | 97 |
| `java.util.regex` | 93 | 0 | 0 | 9 |
| `java.io` | 52 | 22 | 41 | 90 |
| `java.nio` | 151 | 4 | 4 | 166 |
| `java.text` | 19 | 0 | 14 | 45 |
| `java.time` | 0 (ThreeTen-BP, 82 files, mapped by a substitution policy) | 0 | 31 | 88 |
| `java.math` | 11 | 11 | 2 | 8 |
| `java.net` | 16 | 0 | 12 | 79 |
| `java.security` | 11 | 6 | 4 | 190 |

### Presence of what the baseline needed

| Candidate | Missing |
| --- | --- |
| TeaVM | Nothing. Has `Formatter`, `InputStreamReader`, `EOFException`, `Stream`, `Pattern`, `BigInteger`, `BigDecimal`, `ConcurrentHashMap`, `ByteBuffer`, `CharBuffer`, `MessageFormat`, `DecimalFormat`, `TreeMap`, `TreeSet` |
| J2CL | `Formatter`, `InputStreamReader`, `EOFException`, `Pattern`, buffers, `MessageFormat`, `DecimalFormat`, `java.time` |
| CN1 | `Formatter` as a class (it has `String.format`), `Pattern`, `BigInteger`, buffers |
| Avian | Streams, `java.util.function`, `java.time`. ASCII-only `Character`. Dead since 2020 |

## TeaVM in detail

### Strengths

- The only permissive candidate that covers every baseline failure.
- TeaVM compiles ahead of time with no reflection and has a C backend (`core/.../backend/c`, 108 files) and WasmGC as well as JavaScript. The library is not JavaScript-shaped.
- Coupling is concentrated. No file in `util/stream`, `util/function`, `util/regex`, `text` or `math` imports a TeaVM runtime or `jso` package (V). Coupled files: `lang` 42 of 145, `nio` 42 of 151, `util` 18 of 484, `io` 4 of 52.
- `Pattern` is its own engine, 93 files, with no host coupling. Ours calls into Rust today.
- `Character` tables are full Unicode, built from `UnicodeData.txt`.
- 229 test files with about 4970 `@Test` methods under `tests/.../classlib`, in plain JUnit. They can run on OpenJDK 25 as a reference.

### Fork cost

1. **Renaming.** Classes are written as `org.teavm.classlib.java.lang.TString` and TeaVM's compiler renames them to `java.lang.String`. A fork needs a renamer for the `T` prefix and the package.
2. **Native hooks.** `@Import` and `@NoSideEffects` (63 and 73 uses), `@Unmanaged` (60), `@GeneratedBy` (24), `@JSBody` (16), `@InjectedBy` (12), and uses of `Address` and `RuntimeObject`. Each must be re-pointed at our runtime or replaced.
3. **Generated data.** Locale, CLDR, currency and `DoubleAnalyzer` data come from generators under `impl/unicode` and `impl/text` that run inside TeaVM's compiler. `resources/` is 18 MB (`cldr-json.zip`, `tzdata2026d.zip`, `UnicodeData.txt`).
4. **One-way.** Upstream moves fast (100 commits in 4 weeks). Do not plan to track it.

### Known differences from OpenJDK

- `HashMap` is Harmony-style (`THashMap`): no `h ^ h>>>16` spread, new entries go at the head of the bucket, rehash reverses chains. Iteration order differs. One file to rewrite to OpenJDK's documented algorithm. OpenJDK's treeified bins only reorder with 8 or more colliding entries in a table of 64 or more.
- `Formatter` handles only `b h s c d o x f`. No `%e`, `%g`, `%a` or `%t`.
- `java.time` is the ThreeTen backport, not JDK 25's.
- Default locale data is `en` only.
- TeaVM's docs say some classes do not behave exactly as on the JVM.
- `String.hashCode` is the standard `31*h` (V) and `Random` uses the standard constants (V).
- Not verified: whether `Double.toString` matches JDK 19+ shortest output, the Unicode version, `TreeMap` behaviour.

## OpenJDK source as a fallback for exact behaviour

- Licence is GPLv2 with the Classpath exception. Apache and GPL files can share a tree if each file keeps its own licence and no code is pasted across. The exception lets user programs link without becoming GPL, and shipping a binary that embeds those class files means offering their source. This is a reading, not legal advice. The decision belongs to the repo owner.
- Not separable file by file. An import closure seeded from `HashMap` alone, or from `Pattern` or `Instant`, reaches the same 485 files: `java.util` 102, `function` 42, `stream` 39, `concurrent` 38, `io` 34, `time` about 57, `text` 23. It needs 66 boundary classes stubbed (`SharedSecrets`, `JavaLangAccess`, `Unsafe`, `VM`, `Locale*Adapter`, `ForkJoin*`, `Object*Stream`, `sun.nio.cs.*`, `ServiceLoader`) and 88 `java.lang` classes provided.
- Native surface: 537 `native` declarations in `java.base`. `java.lang` 167, `java.util` 29, `java.io` 32. None in `math`, `text`, `time`, `regex`, `stream`, `function`.
- `CharacterData*.java` is generated from templates at JDK build time. `Formatter` and `DecimalFormat` need CLDR data through `LocaleProviderAdapter`. `HashMap` uses `Unsafe` only for deserialization.
- Existence proof: Bytecoder carried JDK 20 `java.base` plus 111 override classes as a one-person project. It is dormant now.
- Compiling the whole JDK is not realistic. GraalVM native-image needs about 198 `@TargetClass` files with 561 `@Substitute`, 802 `@Alias` and 83 `@Delete` in `svm.core` alone. qbicc needs a patcher and an `Unsafe` implementation inside its compiler.

## Rejected

| Candidate | Reason |
| --- | --- |
| J2CL `jre` | `String` is a JavaScript string, `HashMap` wraps a JS `Map`, `isLetter` is ASCII-only, and it lacks formatting, regex, readers and `java.time` |
| Codename One | GPL + exception, no regex or `BigInteger`, `HashMap` natives live in its C runtime. Its 902-line `StringFormatter` is a possible reference for `String.format` |
| Avian `classpath/` | Java 6 era, dead since 2020 |
| GNU Classpath | Last release 0.99 in 2012, Java 1.5 to 6, 597 natives, no `function`, `stream` or `time` |
| Apache Harmony | Retired 2011, Java 6, 3824 files. Ancestor of much of TeaVM's code |
| Android libcore | `Pattern` and `Character` call ICU4C natives |
| RoboVM `rt` | Android-4-era libcore |
| j2objc `jre_emul` | Bound to Objective-C and Foundation |
| qbicc | 248-file overlay on JDK 17u that only its compiler understands. No real commit to the class library since 2025-02 |
| Bytecoder | Dormant |
| JWebAssembly | No class library of its own (U) |

## Plan

1. Compile TeaVM's `classlib` with `javac` as it stands and run the compiler's check-only mode over it. This shows how much of it the compiler handles today, and which compiler gaps it exposes, before any renaming.
2. Decide the fork layout from that measurement.
