# How well the optimizer removes `Optional`

Measured 2026-12-06 on main `468592f` with a measurement-only patch that was not committed. The question came from the owner: does the compiler optimize `Optional` away, and could it? The patch, raw JSON and tables named below stayed in the uncommitted `reports/` folder.

## Conclusion drawn by the reviewer

- Every surviving allocation has one root: a fresh `Optional` meets the shared `empty()` at a join.
- No program code uses an `Optional`'s identity, so representing one as a nullable reference would be provable here.
- That change is not planned now: the evidence is four sites in one program, none of the 164 corpus programs uses `Optional`, and value classes in a later JDK would remove the identity question.
- A smaller step is queued: escape analysis gives up when an allocation is passed along an edge into a block with one incoming edge, which is the inliner's return block and not a merge.


## Result

- **Corpus:** none of the 164 corpus programs uses `Optional`. Their reachable code has no call to `Optional.of`, `ofNullable` or `map`, in program or library code, and no source file names `Optional`. The corpus says nothing about this question.
- **Gateway:** 4 builder calls in program code before optimization. All 4 still allocate after optimization: none is scalar-replaced.
- **Why they survive:** the reasons below all come from the escape pass's own records.
  - 5 copies merge with `empty()` at a join. In every one, escape analysis records the escape one block earlier, where the allocation is passed into a block with a single incoming edge (the inliner's return block). The real join with `empty()` comes after it.
  - 2 builder calls are not inlined at all: `ofNullable` (19 blocks against a limit of 8) and `map` (56 operations against 45), both in `KeyedRoutes.keyFor`.
  - 1 copy, in `SharedVolumeType.fromSlug`, is recorded as merged at a branch, and the classifier found no join after it. The source joins `Optional.of(type)` inside a loop with `Optional.empty()` after it.
  - None is stored in a field or collection, passed to a callee that was not inlined, or captured by a lambda.
- **Identity:** no program code uses an Optional's identity: no reference comparison, `synchronized`, `identityHashCode`, or storing or passing one as `Object`. The only hits are 4 upcasts to `Object` inside `Optional` itself (`ofNullable` ×2, `filter`, `map`). There the lifter types the value that merges a method's two return paths as `Object`.
- **`empty()`:** the static final `empty()` the branch keeps makes the gateway's 7 null checks on Optional values go away (821 to 814 overall), and proves `empty`, `ofNullable`, `map` and `filter` non-null-returning. It halves the `new Optional` operations left in the final IR (16 to 8), because the lazy form copied a `new Optional(null)` into every `empty()` site.

## Method

- **What was measured:** a measurement-only patch (`optional-measurement/optional_measure.rs`, hooked into the `--check --perf` path by `apply.py`; never committed) reads the IR and the optimizer's `DecisionLog`.
  - Before optimization, after pruning to reachable code:
    - every call to `Optional.of`, `ofNullable` or `map` outside `Optional`, the members that can return a new Optional;
    - every identity-sensitive use of a value whose static type is `Optional`.
  - After optimization:
    - every `java.new java/util/Optional` left in the final IR, attributed to the first frame outside `Optional` in its inline chain (`OpFrames`), with the escape pass's recorded `EscapeUse` and the operation it names;
    - builder calls left in the IR, with the inliner's recorded `InlineBlocker`;
    - dereferences the null-check pass left unmarked.
- **Causes:** taken from the records.
  - `Returned`: the containing function is returned from. The calls to it left in the IR are listed with their inline blockers.
  - `MergedAtBranch`: the recorded escape. The tool then follows the value through blocks with one incoming edge to the first real join, and reports whether another incoming value there is an `Optional.empty()` result or a read of Optional's static field, through casts and nested joins. This part reads the IR. The optimizer does not record what the other side of a join is.
  - `PassedToCall`: the callee, with the inliner's or devirtualizer's recorded reason for that call.
  - `StoredInField` on a lambda class: captured by a lambda. Any other field or array store: stored in a field or collection.
- **Checks left:** `get_field`, `put_field`, `array_length`, `array_get`, `array_set`, `invoke_virtual` and `invoke_interface` not marked non-null, plus `invoke_special` with `checks_receiver_null`.
- **Where and on what:** main 468592f, the build host (i9-13900HX), `--check --perf` on the gateway (built as `compile_budget.py` builds it) and every corpus run in `tests/corpus/manifest.toml` (built as `compile_budget.py` builds a corpus run).
  - 167 programs, 165 measured. `avian/Floats` and `avian/Longs` have `--check` findings, so the perf path does not run on them.
  - Raw JSON per program: `optional-measurement/out-A/` (lazy `empty()`) and `out-B/` (static final). Tables: `optional-measurement/summary.md`.

## Allocation sites, gateway

| Builder call | Site | After optimization (static final `empty()`) |
| --- | --- | --- |
| `Optional.ofNullable` | `KeyedRoutes.keyFor`, line 64 | call not inlined (19 blocks, limit 8); an inlined copy elsewhere merges with `empty()` |
| `Optional.map` | `KeyedRoutes.keyFor`, line 67 | call not inlined (56 operations, limit 45); an inlined copy elsewhere merges with `empty()` |
| `Optional.ofNullable` | `KeyedRoutes.lambda$keyFor$1`, line 66 | merges with `empty()` |
| `Optional.of` | `SharedVolumeType.fromSlug`, line 43 | merged at a branch; no join found |

`keyFor` is inlined into more than one place, so one call site can be both a call left in place and an inlined copy elsewhere.

## Survivors by cause (the branch: static final `empty()`)

### Merged with `empty()` at a join: 5

| Site (first frame outside Optional) | Single-edge blocks before the join |
| --- | ---: |
| `Optional.ofNullable` (its own body) | 1 |
| `Optional.map` (its own body) | 1 |
| `KeyedRoutes.keyFor`, line 64 | 1 |
| `KeyedRoutes.keyFor`, line 67 | 1 |
| `KeyedRoutes.lambda$keyFor$1`, line 66 | 1 |

- Escape analysis gives up at the first edge that passes the allocation as a block argument, even when the target block has one incoming edge. Here that block is the inliner's return block.
- Past it, the value meets `empty()` at the join of the method's two return paths: `value != null ? of(value) : empty()` in `ofNullable`, and the same shape in `map`.

### Builder call not inlined: 2

| Builder | Site | Inliner's reason |
| --- | --- | --- |
| `ofNullable` | `KeyedRoutes.keyFor`, line 64 | the callee has 19 blocks; the limit is 8 |
| `map` | `KeyedRoutes.keyFor`, line 67 | the callee has 56 operations; the limit is 45 |

- These callees are measured after their own inlining. Lazy `empty()` made them 24 blocks and 68 operations.

### Merged at a branch, no join reached: 1

| Site | Detail |
| --- | --- |
| `SharedVolumeType.fromSlug`, line 43 | `return Optional.of(type)` inside a `for` loop, `return Optional.empty()` after it |

- The classifier follows `br`, `cond_br` and `switch` edges only. It did not reach the join here, so this one is reported as recorded, without the join's other side.

### Returned across a call that was not inlined: 1, inside `Optional.of`

- `Optional.of`'s own body stays in the final IR with its allocation returned, and no call to it is left in the IR.

### Not seen

- Stored in a field or collection: 0. Passed to a callee that was not inlined: 0. Captured by a lambda: 0.
- The shared empty instance (one `new Optional(null)` in `<clinit>`, stored in `EMPTY`) is excluded from every count above. Under the lazy form it was copied to 9 places in the gateway.

## Identity-sensitive uses

| Use | Program code | Library code | Programs |
| --- | ---: | ---: | ---: |
| Reference `==` or `!=` with something other than null | 0 | 0 | 0 |
| `synchronized` | 0 | 0 | 0 |
| `System.identityHashCode` | 0 | 0 | 0 |
| Upcast to `Object` (stored or passed as `Object`) | 0 | 4 | 1 (gateway) |

- All 4 upcasts are inside `Optional` (`ofNullable` ×2, `filter`, `map`), each feeding a `java.br` to the block where the method's return paths join. The lifter types that merged value as `Object` and the return casts it back. No program code stores or passes an Optional as `Object`.

## `empty()`: lazy against static final

| Gateway | Lazy | Static final |
| --- | ---: | ---: |
| Null checks left | 821 | 814 |
| on an Optional value | 7 | 0 |
| Optional methods not proven non-null-returning | 4 | 0 |
| `new Optional` in the final IR, empty instance included | 16 | 8 |
| `ofNullable` size at the `keyFor` call | 24 blocks | 19 blocks |
| `map` size at the `keyFor` call | 68 operations | 56 operations |

Across all 165 programs the checks left are 45,302 and 45,295. The 7 removed are all the gateway's.

Gateway run time, `compare_builds.py --only gateway --callgrind gateway`, the build host under the exclusive lock, 30 runs after 3 warm-ups, same trees (main 468592f):

| Run | Build | Median ms | p25–p75 | Instructions | L1 read misses | L1 write misses |
| --- | --- | ---: | --- | ---: | ---: | ---: |
| 1 (lazy first) | lazy | 65.3 | 65.1–65.5 | 978.0 M | | |
| 1 | static final | 67.0 | 66.9–67.1 | 976.9 M | | |
| 2 (static final first, cache simulation) | static final | 66.9 | 66.8–67.0 | 976.9 M | 4.67 M | 0.71 M |
| 2 | lazy | 66.7 | 66.6–66.8 | 978.0 M | 4.73 M | 0.75 M |

- Run 1 showed +2.6%. Run 2, in the other order, shows +0.3%. The static final build retires 0.11% fewer instructions and has fewer L1 misses in both runs. The run-1 gap followed the session, not the build, which fits code placement.
- Both builds print what the JVM prints.

## For the research note

- The corpus has no Optional user. Any claim about Optional in general rests on the gateway alone: 4 sites, 1 program.
- On the gateway, no Optional is removed. Three things stop it, most frequent first:
  1. escape analysis treating any block-argument edge as an escape, even into a single-predecessor block;
  2. the join with the shared `empty()` instance at the end of `ofNullable` and `map`. Scalar replacement as built cannot remove an allocation that meets an existing object at a join;
  3. the inliner's size limits on `ofNullable` and `map`.
- Nothing about identity stops it. No program uses an Optional's identity.
- What would change the picture:
  - an escape pass that follows single-edge block arguments (cause 1);
  - representing "empty or a fresh Optional" without an object, for example by splitting the join (cause 2);
  - larger inline limits for small library methods (cause 3).
