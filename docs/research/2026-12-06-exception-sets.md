# Exception-Set Analysis Measurement and Feasibility

Measured 2026-12-06 on branch `throws-measurement` from `main` commit `d68d6e1` with an uncommitted prototype (`crates/brolgac/src/throws.rs`). Measurements ran on the build host, an i9-13900HX (release `brolgac`, `brolgac-lock count`) over `Hello`, `BenchGatewaySlices` (the private gateway slices), `Havlak`, `exp4j`, `minimal-json`, and all 166 compiling corpus programs. One witness was executed on OpenJDK 25.0.5.1 locally. Corpus programs were compiled with `javac -proc:none` and were not executed.

## Question

Two questions are tested here.

1. Can a closed-world `brolgac` analysis state, for each reachable method, the transitive set of `java.lang.Exception` subclasses (including `RuntimeException`, excluding `Error`) that the method can throw, with enough precision to be useful?
2. Can the same analysis drive the six implicit runtime exceptions (`NullPointerException`, `ArrayIndexOutOfBoundsException`, `ClassCastException`, `ArithmeticException`, `NegativeArraySizeException`, `ArrayStoreException`) toward zero in user code by naming each surviving check site and the reason the optimizer kept it?

A third question from the owner cuts across both. Facts read from our own class library (`jstdlib` and TeaVM `classlib`) hold for the native binary `brolgac` builds, yet they may fail on OpenJDK where library internals differ in undocumented ways. Every measurement below therefore appears in two columns.

- **With library bodies (`with lib`).** The full closed-world pipeline analyzes `jstdlib` and `classlib` bodies, inlines library helpers, propagates library non-null returns, and tracks exact throws inside library methods.
- **Without library bodies (`no lib`).** Library methods are treated as opaque signatures. User code does not inline library callees, library methods are excluded from interprocedural non-null return and singleton-field propagation, and calling any non-trivial library method can throw every instantiated `RuntimeException` in the closed world plus any checked `Exception` subclass named in the method's `.class` `Exceptions` attribute.

## Summary of Findings

- **Implicit-check zeroing works and barely depends on library bodies.** Across 166 corpus programs, the optimizer removes 82.1% of user `NullPointerException` checks with library bodies and 81.2% without them (a 0.9 percentage-point gap, 108 unique sites). On the gateway, elimination is 85.0% with library bodies and 79.9% without (15 unique sites, mostly `String` methods returning non-null). Elimination rates for `ArrayIndexOutOfBoundsException` (68.4% corpus, 93.3% gateway), `ArithmeticException` (73.1% corpus), and `NegativeArraySizeException` (94.2% corpus, 100% gateway) are identical in both columns.
- **Transitive method exception sets are bimodal with library bodies and collapse without them.** With library bodies, 50.3% of user methods across the corpus (53.8% on the gateway) throw nothing, 14.9% throw only implicit kinds, 13.4% have a small explicit set of 1 to 3 classes, and 21.4% blow up to 4 or more explicit classes (average 2.82 exceptions per user method). Without library bodies, 38.8% of user methods still prove zero throws (51.0% on the gateway) because they make no library calls, while every method that calls even `String.length()` or `new MyException()` (via `RuntimeException.<init>()`) collapses to all instantiated `RuntimeException` classes (0% in the 1-to-3 explicit bucket, average 10.82).
- **A handful of polymorphic sites cause most of the blow-up.** Four dispatch families account for the bulk of exception-set pollution in `with lib` mode, led by `Object.toString()` (especially via `jrt_string_value_of_obj` on string concatenation), `Object.equals(Object)`, `Object.hashCode()`, and stream/I/O or functional-interface dispatch (`Function.apply`, `Iterator.next`, `OutputStream.write`, `CharSequence.charAt`).
- **The analysis is cheap.** On the build host (`perf stat -r 5`, core 8), running the analysis adds 0.97% user instructions on `Hello` and 1.26% on `BenchGatewaySlices`, well under the 5% compile-time budget. Fixed-point convergence averages 1.61 method evaluations per reachable method across all 166 corpus programs (maximum 1.72).

## Method

### Analysis design

The prototype (`crates/brolgac/src/throws.rs`) runs on the `java` dialect immediately after `opt::run_java_opt`, reusing the compiler's `Reachability`, `ProgramMetadata`, and optimizer `DecisionLog`. It adds no points-to analysis.

1. **Exception universe.** Every concrete, instantiated subclass of `java/lang/Exception` in `Reachability` (plus the six implicit classes when present in metadata) gets a dense bit index. Every `Error` subclass is excluded. Across the corpus, the universe averages 25.6 classes (25 on `Hello`, 26 on `gateway`, 27 on `exp4j`), so each set fits in a single `u64` word.
2. **Explicit throws.** Each `JavaThrowOp` traces its thrown operand backward through copies, casts, locals, and single-definition phis (bounded at 32 steps). When every source is a concrete `JavaNewOp`, it records those exact classes. When a source is a `JavaCatchExceptionOp`, it records the caught-exception flow from the handler's incoming edges (preserving exact types through `finally` catch-and-rethrow blocks). Otherwise it falls back to the static type's instantiated `Exception` subclasses (`static_fallback_athrows`). If the thrown operand is not proven non-null, `JavaThrowOp` also records an implicit `NullPointerException`.
3. **Implicit throws.** The analysis never re-derives check elimination (design principle 6). It reads the post-optimization IR flags (`is_nonnull`, `is_inbounds`, `is_store_safe`, `checks_receiver_null`), surviving `JavaCheckCastOp` ops, non-constant integer `Div`/`Rem` ops, non-constant or negative `JavaNewArrayOp`/`JavaMultiNewArrayOp` sizes, and `JavaMonitorEnterOp`/`JavaMonitorExitOp` null receivers. Each surviving site attaches the exact blocker string from `DecisionLog` (or `NonConstantDivisor` / `NonConstantArrayLength` where the optimizer has no pass). Pre-opt counts are taken on the lifted IR before `opt::run_java_opt`, excluding `<clinit>`. Post-opt sites are deduplicated by `(class, method, descriptor, bytecode_pc)` so inlining does not inflate unique source-site counts, and attributed to user or library using the op's own `BytecodeSite` class rather than the enclosing function.
4. **Calls, interfaces, lambdas, and runtime intrinsics.** Direct calls (`static`, `special`, devirtualized) map to their single target. `JavaInvokeVirtualOp` and `JavaInvokeInterfaceOp` union over every instantiated subtype's resolved target in `ProgramMetadata` (including synthesized lambda classes, which the frontend already adds to the class hierarchy and `Reachability`). Every one of the 88 `MayThrow::Yes` runtime functions in `brolga-rt` is explicitly mapped in a table verified against `brolga_rt::lookup_runtime_fn`. Four runtime helpers that call back into Java (`jrt_string_value_of_obj` calling `Object.toString`, `Throwable` construction/formatting calling `fillInStackTrace`/`getMessage`/`getLocalizedMessage`, and `Class.getEnumConstants` calling `Enum.values`) add synthetic call edges to the closed-world target set.
5. **Handlers.** The lifter lowers every `try` table into a linear dispatch chain of `JavaInstanceOfOp` + `JavaCondBrOp` blocks. The analysis traces each dispatch block once to build a `DispatchPlan` mapping each catch clause's type mask to its handler block (subtracting matched classes from subsequent clauses and from the uncaught escape mask). Any unexpected block shape falls back to keeping all incoming exceptions and increments `nonstandard_dispatch_blocks`. Across all 166 corpus programs and all 5 named benchmarks, `nonstandard_dispatch_blocks` is 0.
6. **Fixed point.** Iterative Tarjan strongly connected components (SCCs) partition the call graph bottom-up. Non-trivial SCCs iterate with a worklist until bitsets stabilize, bounded at `num_methods_in_scc * (universe_size + 2)` evaluations. Both `implicit` and `explicit` exception sets propagate separately through the fixed point so each method reports how much of its total set comes from implicit checks.
7. **Opaque-library column (`no lib`).** A second compile pass sets `OptConfig::opaque_library = true`, which disables inlining of library callees into user callers, filters library methods out of interprocedural non-null returns (`opt/null_check.rs`) and `SingletonFields` (`opt/singleton_fields.rs`), and treats any call from user code to a library method (other than JLS-erased `Object.<init>` and `Record.<init>`) as throwing all instantiated `RuntimeException` subclasses plus every checked `Exception` subclass declared in its `.class` `Exceptions` attribute (`crates/brolga-frontend/src/hierarchy.rs`).

### Soundness audit

Over-approximations make sets larger without lying. They come from six sources in this prototype.

- Class-hierarchy dispatch unions every instantiated implementer of a virtual or interface call, ignoring receiver value flow (for example, `Object.hashCode()` inside `Set.contains(Object)` unions all 36 `hashCode()` overrides in the gateway even when the receiver is a `String`).
- Missing value-range and path-sensitivity analyses leave unreachable guards alive (for example, `String.substring(colonIdx + 1)` after `lastIndexOf(':')`, `actual[i]` after `if (expected.length != actual.length) return false`, and `Pipe.link()` reuse checks on a freshly created stream).
- `jrt_system_arraycopy` maps conservatively to `{NullPointerException, ArrayIndexOutOfBoundsException, ArrayStoreException}` regardless of whether source and destination are identical primitive array types (for example, `Arrays.copyOf(char[], int)` inherits `ArrayStoreException`).
- `jrt_string_value_of_obj` on erased `Object` unions all instantiated `Object.toString()` overrides.
- `static_fallback_athrows` on an unknown thrown reference falls back to all instantiated `Exception` subclasses of its static type.
- `no lib` mode treats even pure library constructors such as `RuntimeException.<init>()` as throwing every `RuntimeException`.

Under-approximations would make a feature lie, so every boundary was audited.

- **Verified covered.** All 88 `MayThrow::Yes` runtime functions (panic-checked against `brolga_rt`), `jrt_string_value_of_obj` and `Throwable` callbacks, `Class.getEnumConstants`, `JavaThrowOp` with a nullable operand, `JavaMonitorEnterOp`/`JavaMonitorExitOp` null receivers, inline `String.charAt` bounds checks (`StringIndexOutOfBoundsException`), and non-receiver null checks inside runtime string/array helpers (`String.concat`, `startsWith`, `endsWith`, `indexOf`, `compareTo`, `System.arraycopy`, `Arrays.newArray`, `Double.parseDouble`, `Float.parseFloat`, `Throwable.addSuppressed`).
- **Scope boundary (`Error`).** `JavaInitClassOp` throws only `Error` subclasses (`ExceptionInInitializerError`, `NoClassDefFoundError`), `StackOverflowError` fires in function prologues, and `OutOfMemoryError` fires on failed allocation. None are subclasses of `java/lang/Exception`, so excluding them matches the question's specification, yet any optimizer pass that drops pending-exception checks must track `Error` too (see Feature 3).
- **Prototype-only caveat in `no lib` mode.** `opt/load_elim.rs` (`StableFields`) was not masked for library classes under `opaque_library`. Load elimination never removes an exception check itself, though a folded library field could indirectly feed a later pass. A production `no lib` mode must mask `StableFields` for library classes as well.
- **Unchecked native/reflection boundaries.** Native methods not in `brolga-rt` already fail compilation as unsupported findings, and reflection is declined under the closed world (design principle 4), so neither creates silent gaps.

## Numbers

### Exception-set size distribution per method

All counts exclude `<clinit>` methods and cover reachable methods in each program. `only imp` means at least one implicit exception and zero explicit throws. `exp 1-3` and `exp 4+` count methods with 1 to 3 or 4+ explicit exception classes (regardless of implicit exceptions). `imp / tot` is the fraction of `(method, exception)` pairs across all methods that can be raised by an implicit check.

#### User methods (`with lib` vs `no lib`)

| Program | User methods | 0 throws (`with` / `no`) | Only implicit (`with` / `no`) | Explicit 1-3 (`with` / `no`) | Explicit 4+ (`with` / `no`) | Avg set size (`with` / `no`) | Has NPE (`with` / `no`) | Implicit share of slots (`with` / `no`) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `hello` | 1 | 0 / 0 | 0 / 0 | 0 / 0 | 1 / 1 | 15.00 / 20.00 | 100% / 100% | 33.3% / 5.0% |
| `gateway` | 104 | 56 (53.8%) / 53 (51.0%) | 13 (12.5%) / 9 (8.7%) | 4 (3.8%) / 0 (0.0%) | 31 (29.8%) / 42 (40.4%) | 3.26 / 8.62 | 43.3% / 46.2% | 46.6% / 5.9% |
| `havlak` | 138 | 53 (38.4%) / 52 (37.7%) | 26 (18.8%) / 23 (16.7%) | 0 (0.0%) / 0 (0.0%) | 59 (42.8%) / 63 (45.7%) | 3.71 / 9.41 | 57.2% / 58.0% | 59.8% / 23.0% |
| `exp4j` | 147 | 39 (26.5%) / 36 (24.5%) | 41 (27.9%) / 14 (9.5%) | 51 (34.7%) / 0 (0.0%) | 16 (10.9%) / 97 (66.0%) | 2.46 / 14.69 | 46.9% / 75.5% | 47.5% / 6.3% |
| `minimal-json` | 160 | 45 (28.1%) / 40 (25.0%) | 13 (8.1%) / 3 (1.9%) | 24 (15.0%) / 0 (0.0%) | 78 (48.8%) / 117 (73.1%) | 4.35 / 16.30 | 63.8% / 73.8% | 46.8% / 7.4% |
| **Corpus (166 programs)** | **4,403** | **2,214 (50.3%) / 1,709 (38.8%)** | **658 (14.9%) / 403 (9.2%)** | **588 (13.4%) / 0 (0.0%)** | **943 (21.4%) / 2,291 (52.0%)** | **2.82 / 10.82** | **42.2% / 58.7%** | **46.4% / 6.6%** |

Grouped by total set size instead of explicit size, `corpus_166` user methods break down as 50.3% zero, 24.8% small (1 to 3 total), and 24.9% large (4+ total) with library bodies, versus 38.8% zero, 8.9% small (1 to 3 total), and 52.2% large (4+ total) without library bodies.

#### Library methods (`with lib` only; opaque in `no lib`)

| Program | Library methods | 0 throws | Only implicit | Explicit 1-3 | Explicit 4+ | Avg set size | Implicit share of slots |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `hello` | 284 | 125 (44.0%) | 25 (8.8%) | 77 (27.1%) | 57 (20.1%) | 2.80 | 43.0% |
| `gateway` | 1,136 | 626 (55.1%) | 73 (6.4%) | 240 (21.1%) | 197 (17.3%) | 2.45 | 46.0% |
| `havlak` | 285 | 125 (43.9%) | 25 (8.8%) | 77 (27.0%) | 58 (20.4%) | 2.80 | 42.9% |
| `exp4j` | 425 | 175 (41.2%) | 35 (8.2%) | 127 (29.9%) | 88 (20.7%) | 2.69 | 45.5% |
| `minimal-json` | 365 | 143 (39.2%) | 27 (7.4%) | 120 (32.9%) | 75 (20.5%) | 2.87 | 42.4% |
| **Corpus (166 programs)** | **54,901** | **23,968 (43.7%)** | **5,020 (9.1%)** | **14,644 (26.7%)** | **11,269 (20.5%)** | **2.85** | **44.0%** |

### Implicit exception sites in user code

Counts below are unique user bytecode sites (`pre-opt` before `opt::run_java_opt`, `rem` surviving after optimization). Blocker counts are raw post-opt IR op counts (including inlined copies) because `DecisionLog` records each surviving op.

#### Corpus aggregate (166 programs, user sites)

| Implicit exception | Pre-opt | Remaining `with lib` (% removed) | Remaining `no lib` (% removed) | Top blockers (`with lib`, raw ops) |
| --- | ---: | ---: | ---: | --- |
| `NullPointerException` | 11,929 | 2,137 (82.1%) | 2,245 (81.2%) | `InstanceFieldLoad` (1,577), `MethodParameter` (638), `StaticFieldLoad` (352), `BranchMergePhi` (191), `UnprovenCallReturn` (149 top) |
| `ArrayIndexOutOfBoundsException` | 1,662 | 525 (68.4%) | 525 (68.4%) | `NoLengthTest` (575), `CounterNotComparedWithLength` (131), `NotProvenNonNegative` (22) |
| `ClassCastException` | 564 | 418 (25.9%) | 414 (26.6%) | `KnownOnlyAs("java/lang/Object")` (575), `TypeUnknown` (295), `KnownOnlyAs("[Ljava/lang/Object;")` (21) |
| `ArithmeticException` | 130 | 35 (73.1%) | 35 (73.1%) | `NonConstantDivisor` (55) |
| `NegativeArraySizeException` | 549 | 32 (94.2%) | 32 (94.2%) | `NonConstantArrayLength` (48) |
| `ArrayStoreException` | 707 | 93 (86.8%) | 69 (90.2%) | `ValueTypeUnknown` (72), `ElementTypeUnknown` (68) |

Two subtle artifacts surfaced in the two-column comparison.

- **`ArrayStoreException` has 24 fewer surviving user sites without library bodies (69 vs 93)** across three J2CL tests (`foreachstatement`, `varargs`, `methodreferences`), and `ClassCastException` has 4 fewer (414 vs 418). Inlining `Integer.valueOf(int)` turns a static call whose return descriptor is `java/lang/Integer` into a cache-branch block-argument phi (`CACHE[i + 128]` vs `new Integer(i)`). `opt/type_check.rs` (`lookup_fact`) does not merge `TypeFact` across block-argument phis, so inlining loses the exact `Integer` type and leaves `aastore` and `checkcast` guarded. Fixing phi type-merging in `type_check.rs` would eliminate this regression.
- **On `Havlak`, `ClassCastException` counts 21 pre-opt vs 22 unique post-opt sites** (`-4.8%`). Synthesized lambda bridges carry no `BytecodeSite` (`pc: None`), so when one bridge's `JavaCheckCastOp` is inlined into an enclosing user method, its fallback deduplication key changes from the bridge's `(class, method, None)` to the caller's, creating one extra key while actual elimination is 0%.

#### Named benchmarks (user sites, `pre-opt` -> `with lib` / `no lib`)

| Program | NPE | AIOOBE | CCE | AE | NASE | ASE |
| --- | --- | --- | --- | --- | --- | --- |
| `gateway` | 293 -> 44 (85.0%) / 59 (79.9%) | 60 -> 4 (93.3%) / 4 (93.3%) | 24 -> 18 (25.0%) / 18 (25.0%) | 1 -> 1 / 1 | 7 -> 0 (100%) / 0 (100%) | 53 -> 0 (100%) / 0 (100%) |
| `havlak` | 536 -> 136 (74.6%) / 136 (74.6%) | 55 -> 44 (20.0%) / 44 (20.0%) | 21 -> 22 / 22 | 0 -> 0 / 0 | 13 -> 10 (23.1%) / 10 (23.1%) | 20 -> 6 (70.0%) / 6 (70.0%) |
| `exp4j` | 506 -> 152 (70.0%) / 156 (69.2%) | 114 -> 106 (7.0%) / 106 (7.0%) | 22 -> 22 (0%) / 22 (0%) | 0 -> 0 / 0 | 7 -> 3 (57.1%) / 3 (57.1%) | 2 -> 0 (100%) / 0 (100%) |
| `minimal-json` | 640 -> 121 (81.1%) / 123 (80.8%) | 14 -> 8 (42.9%) / 8 (42.9%) | 19 -> 19 (0%) / 19 (0%) | 0 -> 0 / 0 | 6 -> 3 (50.0%) / 3 (50.0%) | 0 -> 0 / 0 |

On `gateway`, the 15 NPE sites lost in `no lib` mode come almost entirely from `String.substring` (7 raw ops), `Enum.name` (3 extra ops), and `Optional` / `String.split` calls whose non-null returns are known only from library bodies.

### Ten precise non-trivial user methods

Synthetic lambda bridges and trivial getters are excluded.

| # | Program & method | `with lib` set | `no lib` size | Why it is precise |
| --- | --- | --- | ---: | --- |
| 1 | `gateway`: `FetchMetadata.fromAnotherOrigin()` | `{}` (0) | 0 | Enum comparisons on `this.site`; holds in both columns |
| 2 | `exp4j`: `Tokenizer.isAlphabetic(int)` | `{}` (0) | 22 | Calls `Character.isLetter(int)`, proven non-throwing from library body |
| 3 | `gateway`: `BlockedRoute.matches(String, String)` | `{NullPointerException}` (1) | 21 | Only `this.method` field dereference can fail (`String.equals`/`equalsIgnoreCase` proven clean) |
| 4 | `exp4j`: `Function.isValidFunctionName(String)` | `{StringIndexOutOfBoundsException}` (1) | 22 | Guards `name == null`, so NPE is completely eliminated; only `String.charAt` bounds remain |
| 5 | `havlak`: `som.Vector.at(int)` | `{ArrayIndexOutOfBoundsException}` (1) | 1 | Pure array index access; holds in both columns |
| 6 | `gateway`: `SubdomainParser.parseSubdomain(String)` | `{NullPointerException, StringIndexOutOfBoundsException}` (2) | 21 | Unchecked `subdomain` parameter plus `String.substring` range; no library blow-up |
| 7 | `minimal-json`: `JsonWriter.getReplacementChars(char)` | `{ArrayIndexOutOfBoundsException, NullPointerException}` (2) | 2 | Pure user array lookup; holds in both columns |
| 8 | `gateway`: `SubdomainParser.parse(String, String)` | `{IllegalStateException, NullPointerException, StringIndexOutOfBoundsException}` (3) | 21 | Full host-header parser narrowed to 3 classes despite calling `stripPort` and `chars().allMatch(...)` |
| 9 | `exp4j`: `ArrayStack.pop()` | `{ArrayIndexOutOfBoundsException, EmptyStackException, NullPointerException}` (3) | 22 | Exact explicit domain exception (`EmptyStackException`) plus two uneliminated array checks |
| 10 | `minimal-json`: `PrettyPrint.indentWithSpaces(int)` | `{ArrayIndexOutOfBoundsException, IllegalArgumentException, NegativeArraySizeException}` (3) | 21 | Zero NPE; exact domain `IllegalArgumentException` plus array allocation and `Arrays.fill` |

Notice the split. Three of the ten (#1, #5, #7) make no library calls and stay exact in `no lib` mode. Seven of the ten (#2, #3, #4, #6, #8, #9, #10) drop from 0-3 classes to 21-22 classes as soon as library bodies are treated as opaque.

### Ten user methods where the answer is useless

| # | Program & method | `with lib` size | `no lib` size | Why the answer is useless |
| --- | --- | ---: | ---: | --- |
| 1 | `gateway`: `BenchGatewaySlices.main(String[])` | 18 / 26 | 21 | Entry point unions every slice, `System.out.println` I/O, and regex/collection dispatch |
| 2 | `gateway`: `KeyedRoutes.keyFor(...)` | 15 / 26 | 21 | Calls `Function.apply` (10 lambdas) and `PathPattern.matches` (`String.split` regex engine) |
| 3 | `gateway`: `PathPattern.matches(String, String)` | 15 / 26 | 21 | `String.split("/", -1)` routes through `Pattern.<init>` -> `RegexParser` -> `HashMap` -> `Object.equals` (35 targets) |
| 4 | `gateway`: `FetchMetadata.byToken(Token[])` | 15 / 26 | 21 | `Arrays.stream(...).collect(toUnmodifiableMap(...))` hits `Set.contains` (5 targets), `Function.apply` (10 lambdas), and `Object.hashCode` (36 targets) |
| 5 | `gateway`: `BlockedRoute.toString()` | 10 / 26 | 21 | Record `invokedynamic` string concat calls `jrt_string_value_of_obj` -> `Object.toString()` (41 targets, including `Matcher.toString()` and `AbstractMap.toString()`) |
| 6 | `havlak`: `Havlak.innerBenchmarkLoop(int)` | 15 / 25 | 20 | `som.Vector.forEach` (9 lambdas) -> `Set.contains` -> `Object.equals` (8 targets, pulling in `ByteBuffer.equals` and `ReadOnlyBufferException`) |
| 7 | `minimal-json`: `JsonParser.parse(String)` | 14 / 26 | 21 | Catch block wraps `IOException` with string concatenation hitting `Object.toString()` (19 targets), plus `Integer.parse` and `StringReader` |
| 8 | `exp4j`: `ExpressionBuilder.build()` | 14 / 27 | 22 | `HashMap` iteration plus `ShuntingYard` plus `Object.equals`/`hashCode` and `Arrays.copyOf` (`System.arraycopy`) |
| 9 | `exp4j`: `Expression.evaluate()` | 12 / 27 | 22 | Virtual dispatch over 32 `Function.apply` and 9 `Operator.apply` subclasses plus `ArrayStack.push` (`System.arraycopy`) |
| 10 | `minimal-json`: `JsonValue.asInt()` | 11 / 26 | 21 | A one-line `throw new UnsupportedOperationException("Not a number: " + toString())` blows up to 11 classes solely through `toString()` concatenation |

### Top causes of imprecision

Ranked by `(caller, exception)` pairs contributed across all 166 corpus programs (`with lib` mode):

| Cause | Kind | Corpus pairs | Corpus sites | Max fanout (example) | Gateway pairs (fanout) |
| --- | --- | ---: | ---: | --- | --- |
| `Object.toString()` via `jrt_string_value_of_obj` | runtime callback | 19,332 | 2,065 | 46 (`avian__Strings`) | 220 (41) |
| `Object.equals(Object)` | virtual | 13,958 | 1,949 | 38 (`avian__Strings`) | 384 (35) |
| `Object.hashCode()` | virtual | 12,250 | 1,703 | 39 (`avian__Strings`) | 308 (36) |
| `CharBufferImpl.getChar(int)` / `CharBuffer.getChar(int)` | virtual | 10,704 | 2,672 | 2 (`awfy__Bounce`) | 48 (2) |
| `Object.toString()` | virtual | 6,742 | 720 | 46 (`avian__Strings`) | 180 (41) |
| `OutputStream.write([BII)` / `OutputStream.flush()` | virtual | 9,351 | 2,000 | 4 (`avian__Strings`) | — |
| `CharSequence.charAt(int)` | interface | 3,709 | 927 | 4 (`j2cl__interfacedevirtualize`) | 996 (2) |
| `Iterator.next()` | interface | 2,052 | 377 | 18 (`commonmark-java`) | 114 (8) |
| `Function.apply(Object)` | interface (lambdas) | — | — | 10 (`gateway`, all 10 lambdas) | 120 (10) |
| Static-fallback `athrow` | `athrow` | 350+ | 70 | `java/lang/Object` (259 pairs, 7 sites) | 13 (`PatternSyntaxException`) |

`Object.toString()`, `Object.equals(Object)`, and `Object.hashCode()` alone produce 52,282 exception pairs across the corpus. Static-fallback `athrow` is minor by comparison (only 70 sites in 166 programs). Functional interfaces with lambdas (`Function.apply` in `gateway`, `ForEachInterface.apply` in `havlak`) stay localized to callers of higher-order combinators, where they merge every lambda implementing that functional interface.

### Five witnesses (three hand-checked, one triggered on OpenJDK 25)

1. **`BlockedRoute.matches(String, String)` -> `NullPointerException`** (`gateway`, **hand-checked and verified on OpenJDK 25**). The shortest witness has 0 hops and ends at `BlockedRoute.java:34` (`java.invoke_special`, blocker `InstanceFieldLoad`). By inspection, `BlockedRoute` is `public record BlockedRoute(HttpMethod method, String path)` with no null check in its constructor, and line 34 runs `method.name().equals(requestMethod) && path.equalsIgnoreCase(requestPath)`. Passing `method = null` throws NPE at line 34. Compiling `BlockedRoute.java` with a 5-line probe calling `new BlockedRoute(null, "/api/v1/attachments").matches("POST", "/api/v1/attachments")` on OpenJDK 25.0.5.1 produced the exact stack trace below.
   ```text
   Exception in thread "main" java.lang.NullPointerException: Cannot invoke "com.example.gateway.catalog.BlockedRoute$HttpMethod.name()" because "this.method" is null
       at com.example.gateway.catalog.BlockedRoute.matches(BlockedRoute.java:34)
       at WitnessProbe.main(WitnessProbe.java:6)
   ```
   Under `with lib`, the analysis reports `{NullPointerException}` alone; under `no lib`, it reports 21 exceptions because `Enum.name()` and `String.equals`/`equalsIgnoreCase` are opaque.

2. **`FetchMetadata.credentialed(String, boolean)` -> `IndexOutOfBoundsException`** (`gateway`, **hand-checked false positive from `Object.hashCode()` dispatch**). The 2-hop witness leaves `FetchMetadata.java:180` (`PAGE_LOAD_METHODS.contains(method)` in inlined `isPageLoad`) to `TemplateCollections$NElementSet.contains(Object)` (interface dispatch, 5 targets), then leaves `TemplateCollections.java:357` (`Math.abs(o.hashCode()) % data.length`) to `ByteBuffer.hashCode()` (virtual dispatch, 36 targets), and ends at `ByteBufferImpl.java:117` (`ByteBufferImpl.get(int)`, `athrow java.lang.IndexOutOfBoundsException`). Every edge exists in the class hierarchy and `classlib/src/java/nio/ByteBufferImpl.java:117` literally throws `IndexOutOfBoundsException`, yet at runtime `PAGE_LOAD_METHODS` is `Set.of("GET", "HEAD")` (`TwoElementSet`) and `method` is a `String`, so `ByteBuffer.hashCode()` is unreachable here. The witness pinpoints why `FetchMetadata.credentialed` gets polluted without guessing.

3. **`SubdomainParser.parse(String, String)` -> `IllegalStateException`** (`gateway`, **hand-checked false positive from a fresh-stream reuse guard**). After inlining `stripPort` and `IntStream.allMatch`, the 0-hop witness ends at `jstdlib/java/util/stream/Pipe.java:32` (`Pipe.link`, `athrow java.lang.IllegalStateException`). By inspection, `SubdomainParser.java:67` creates a fresh `IntStream` via `afterColon.chars()` and consumes it once with `.allMatch(Character::isDigit)`, while `Pipe.link()` checks `if (used) throw new IllegalStateException(USED);`. Because the optimizer does not track boolean fields on newly allocated stream objects across helper calls, the reuse guard survives.

4. **`Expression.evaluate()` -> `ArithmeticException`** (`exp4j`, genuine domain exception). The 1-hop witness leaves `Expression.java:189` (`Expression.evaluate` -> `Operators$6.apply([D)D`, virtual dispatch across 9 operator subclasses) and ends at `Operators.java:65` (`athrow java.lang.ArithmeticException`, division by zero).

5. **`JsonParser.parse(String)` -> `ParseException`** (`minimal-json`, genuine domain exception). The 1-hop witness leaves `JsonParser.java:91` (`JsonParser.parse(String)` -> `JsonParser.parse(Reader, int)`, direct `special` call, 1 target) and ends at `JsonParser.java:155` (`athrow com.eclipsesource.json.ParseException`). By contrast, the same method's `ArrayIndexOutOfBoundsException` witness leaves `JsonParser.java:94` via `jrt_string_value_of_obj` -> `Object.toString()` (19 targets) -> `AbstractMap.toString()` -> `AbstractStringBuilder.java:223`.

### Compile-time cost

Measured on the build host (`brolgac-lock count`, core 8, `perf stat -r 5 -e instructions:u,instructions`) comparing release `brolgac` with and without `--throws-report bench` (running the single `with lib` analysis pass, excluding JSON serialization).

| Program | Mode | User instructions | Total instructions | Delta (user) |
| --- | --- | ---: | ---: | ---: |
| `hello` | without throws | 2,835,543,983 | 3,033,233,472 | — |
| `hello` | with throws | 2,863,050,237 | 3,060,732,185 | +27,506,254 (**+0.97%**) |
| `gateway` | without throws | 9,506,199,794 | 9,839,809,934 | — |
| `gateway` | with throws | 9,626,482,044 | 9,960,512,242 | +120,282,050 (**+1.26%**) |

Fixed-point work scales linearly across the corpus. Across all 166 programs, total method evaluations average 1.61 per reachable method (maximum 1.72, largest SCC 49 methods).

## What the Numbers Mean

The two goals in the brief give different verdicts, and the owner's two-column split sharpens both.

1. **Driving implicit exceptions toward zero works today and is portable to OpenJDK.** The optimizer already eliminates 82% of user NPEs, 68% of AIOOBEs, 73% of AEs, 87% of ASEs, and 94% of NASEs across 166 programs, and almost every proven-safe site holds even with library bodies treated as opaque. The remaining user sites are concrete and actionable. On the gateway, 44 NPE sites, 4 AIOOBE sites, 18 CCE sites, and 1 AE site survive, each with a file, line, and blocker (`InstanceFieldLoad`, `MethodParameter`, `CounterNotComparedWithLength`, `KnownOnlyAs("java/lang/Object")`). A developer can inspect those 67 sites directly (and as `BlockedRoute.java:34` showed, some are real unguarded nulls).
2. **Whole-method transitive exception sets are half useful and half noisy, and they rely heavily on library bodies.** With library bodies, 75% of corpus user methods (and 70% on `gateway`) have 0 to 3 total exceptions, which is readable and informative. The other 25% to 30% include every method that formats a string with `Object.toString()`, looks up a key in a generic `HashMap`/`Set`, calls `String.split`, or invokes a `Function` lambda; those methods report 10 to 18 exceptions, mostly false positives. Without library bodies, the transitive set query is useful only for pure user leaf methods (38.8% of corpus, 51.0% on `gateway`) because any call to the standard library injects all `RuntimeException`s.
3. **One cheap precision win stands out.** Record `toString()` / `equals()` / `hashCode()` (`invokedynamic`) and `StringConcatFactory` recipes know the exact static field types (for example, `BlockedRoute` has `HttpMethod` and `String`, not `Object`), yet lowering through `jrt_string_value_of_obj` erases them to `Object.toString()`. Specializing `toString` / `equals` / `hashCode` dispatch on the receiver's known static type (rather than erasing to `Object` inside helpers) would cut a large share of the top three imprecision causes without points-to analysis. A second small win is merging `TypeFact` across block-argument phis in `opt/type_check.rs`, which removes the `Integer.valueOf` inlining regression on `ArrayStoreException` and `ClassCastException`.

## What Features Built on This Would Look Like

### 1. Query on `--check --format=json`

`brolgac --check --format=json` (`crates/brolgac/src/check.rs`, schema version 2) already runs the optimizer when reporting `performance` findings. Extending it with an opt-in `--throws` flag (bumping the JSON schema version to 3) would emit two arrays for user code.

- **`implicit_sites`** lists every surviving user implicit-check site, carrying `(exception, class, method, file, line, pc, blocker, holds_without_library_bodies)`.
- **`methods`** lists each reachable user method with `(total, implicit, explicit, holds_without_library_bodies)`, paired with on-demand shortest witnesses (`--witness <method>`, or witnesses for the first N implicit sites) so the JSON stays compact by default.

Each entry carries a `library_dependent` flag (or reports both `binary` and `portable` columns), making it explicit whether an answer holds only for the `brolgac` binary or also on OpenJDK.

### 2. Project assertions in `brolga.toml`

`brolga.toml` already holds project-level rules that govern every build (`crates/brolgac/src/project.rs`, design principle 1). A `[throws]` table could let a project lock down either implicit checks or method sets, failing `--check` (or the build) with a shortest witness when violated.

```toml
[throws]
# Scope: "binary" (reads library bodies) or "portable" (opaque library signatures)
scope = "portable"

# Forbid surviving implicit checks in selected packages or classes
forbid_implicit = [
    { target = "com.example.gateway.proxy.*", exceptions = ["NullPointerException", "ArrayIndexOutOfBoundsException"] },
]

# Cap allowed transitive exceptions on a specific entry point or method
allow = [
    { method = "com.example.gateway.auth.FetchMetadata.fromAnotherOrigin()Z", exceptions = [] },
]
```

Implicit-site assertions (`forbid_implicit`) work cleanly even under `scope = "portable"`, because implicit-check elimination barely depends on library bodies. Whole-method `allow` assertions are practical under `scope = "binary"` for narrow methods (0 to 3 exceptions) and under `scope = "portable"` only for pure user code.

### 3. Optimizer dropping exception checks after proven non-throwing calls

Codegen currently emits a `JRT_PENDING_EXCEPTION != 0` branch after every non-inlined Java call, verified by `crates/brolgac/src/codegen/pending_check.rs`. Dropping those checks requires a **stricter** analysis than the `Exception`-only sets measured here, for two codebase-verified reasons.

1. **Every Java method can currently throw `Error`.** Function prologues check the stack limit and throw `StackOverflowError` (`codegen/emit.rs:280`), and every heap allocation can throw `OutOfMemoryError` (`brolga-rt/src/gc.rs:546`). A method with an empty `Exception` set can still leave `JRT_PENDING_EXCEPTION` non-zero. To drop a post-call `JRT_PENDING_EXCEPTION` check safely, the compiler must prove a callee throws **no `Throwable` at all**, meaning no `Exception`, no `Error`, no allocation, no `JavaInitClassOp`, and no stack-overflow check (a non-recursive leaf function whose prologue omits the stack check). `pending_check.rs` must also be updated to consult that proven-nothrow set.
2. **Inlining already captures most small leaf calls.** Most pure leaf methods that neither allocate nor recurse are already inlined by `opt/inline.rs`. Inside `try` blocks, `JavaCheckExceptionOp` (`opt/check_exception.rs`) can still be simplified when a callee's `Exception` set is disjoint from the `catch` types (bypassing the dispatch chain to unwind directly on `Error`), though `try` blocks around non-inlined pure calls are rare in benchmarks.

This feature is therefore a separate, narrower `no-throwable` analysis whose payoff must be measured with `hyperfine` before keeping (design principle 5).

## Recommendation

Build in this order.

| Order | Feature | T-shirt size | Why this order |
| --- | --- | :---: | --- |
| 1 | **`--check --format=json` implicit-sites and throws query** (plus `opt/type_check.rs` phi merge and static-type `toString` specialization) | **M** | Delivers immediate value for implicit-check zeroing (which is already 82% eliminated and portable to OpenJDK), surfaces blockers and witnesses before anyone commits to a config syntax, and lets us measure how much precision improves after fixing `toString` erasure. |
| 2 | **Project assertions in `brolga.toml`** (starting with `forbid_implicit` and `scope = "binary" \| "portable"`) | **S** | Small layer on top of Feature 1 once the JSON schema and witness output settle. Keeps implicit checks at zero in CI without false failures on opaque library calls. |
| 3 | **Optimizer dropping `JRT_PENDING_EXCEPTION` checks on proven no-`Throwable` calls** | **M** | Do last and measure with `hyperfine`. Requires tracking `Error` (stack checks, allocations, `<clinit>`), updating `pending_check.rs`, and proving that enough non-inlined leaf calls remain after `opt/inline.rs` to move runtime performance. |

## What Must Change to Make the Prototype Mergeable

The uncommitted prototype in `crates/brolgac/src/throws.rs` (2,981 lines) was built for measurement, not production. Turning it into Feature 1 requires six concrete changes.

1. **Remove the dual-compile `--throws-report` CLI flag and integrate with `--check`.** Running the full optimizer twice for a single flag is only for this study. Production should run the analysis once after `opt::run_java_opt` inside `check.rs`, selecting `binary` or `portable` mode via a single flag rather than compiling twice.
2. **Mask `StableFields` in `opt/load_elim.rs` under `opaque_library`.** Ensure `portable` mode reads zero facts from library bodies across every optimization pass.
3. **Preserve `BytecodeSite` on synthesized lambda bridges.** Fix the missing `pc: None` site on lambda casts so deduplication never splits one lambda check across callers (the `havlak` 21 -> 22 artifact).
4. **Replace the hardcoded runtime throw table with metadata on `brolga_rt::RuntimeFnSpec`.** Today `runtime_throw_spec` in `throws.rs` duplicates every `MayThrow::Yes` function name from `brolga-rt` (checked by an assertion). Moving the thrown-exception list onto `brolga-rt`'s own descriptor table obeys the single-definition rule in `AGENTS.md` and cannot drift.
5. **Split `throws.rs` cleanly and add differential / regression fixtures.** Separate the core fixed-point solver from JSON formatting and witness search, and add focused fixtures where each implicit kind and witness must appear and where each must disappear (design principle 6), plus a corpus-level soundness check verifying that no exception thrown at runtime by differential tests is ever absent from its method's computed set.
6. **Guard compile-time budget.** Keep the analysis behind `--check --throws` (or `--throws-report`) so normal compilation pays 0% until an assertion or optimization pass needs it, and verify `just verify` (including `just compile-budget`).
