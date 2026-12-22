# Why are the YAML loop's small methods slow?

Written 2026-12-21 for issue #513. Measured on `main` at `1121897`, against GraalVM CE 25 Native Image. The prototypes named here were never merged.

## Answer

- Five small methods run 1,034 M instructions against Native Image's 537 M. That is 19% of the 2,555 M that separate the two binaries on the whole loop (6,839 M against 4,284 M).
- Three causes make most of the extra: interface dispatch, the frame pointer and the test for a pending exception.
- Proving the class a field holds removes most of the interface dispatch. It was built afterwards.
- The frame pointer, the pending test and callee-saved registers are conventions or Cranelift behaviour.

## Method

| Item | Value |
| --- | --- |
| Program | The SnakeYAML loop of the corpus, argument 40, equal checksums on both binaries |
| Counts | Callgrind with `--dump-instr=yes`, in the locked-down container |
| Native Image | A build with symbols, `.text` equal to the timed one |
| A "method" | The method and what it calls, without the scanner's fetch, the regular expression engine and allocation |
| Causes | A script labels each instruction by pattern. The executed instructions of the five methods were read to check it |
| Times | Core 8 of the reference machine, median of 30 runs |

## The five methods

| Method | Calls | brolgac a call | Native Image a call |
| --- | ---: | ---: | ---: |
| `ScannerImpl.needMoreTokens` | 2,096,920 | 112.8 | 41.2 |
| `ScannerImpl.stalePossibleSimpleKeys` | 2,192,360 | 81.7 | 25.6 |
| `ScannerImpl.checkToken` | 1,456,680 | 156.8 | 79.3 |
| `CharConstants.has(int, String)` | 1,060,383 | 84.6 | 98.1 |
| `BaseScalarResolver.resolve` | 463,600 | 647.0 | 376.6 |

- The first three call `isEmpty` or `get` on a field that only ever holds an `ArrayList` or a `LinkedHashMap`. Native Image reads the list's size. We walked the interface table and called.
- `stalePossibleSimpleKeys` saves five callee-saved registers in its prologue, although 91% of calls return early.
- `resolve` loads about 30 constant addresses on each loop entry and spills them.
- `has(int)` stays a call of ours (4.47 M calls). Its receiver is a `static final` field that we do not prove non-null.
- Cranelift builds a boolean result with branches, where Native Image uses `cmp` and `sete`.

## Causes

Millions of instructions over the five methods, ours minus theirs.

| Cause | Extra M | Who can remove it |
| --- | ---: | --- |
| Interface dispatch | 128.9 | Our optimizer, where the class is proven |
| Frame pointer | 111.4 | A changed convention and a Cranelift patch |
| Pending-exception test | 108.9 | A changed convention for most calls |
| Runtime functions | 87.5 | Partly real. Native Image runs the same work inline |
| Callee-saved registers | 54.2 | Cranelift, which does no shrink wrapping |
| Spill and reload | 38.8 | Cranelift and the stack-map convention |
| Boolean built through branches | 25.4 | Cranelift or our optimizer |
| Constants loaded away from their use | 16.3 | Cranelift |
| Call and argument moves | 10.5 | Follows inlining |
| Virtual dispatch | 9.5 | Our optimizer |
| Bounds, initialization, null and type checks | 4.0 | Even on both sides |
| Stack check, safepoint poll, padding, frame size | -73.7 | Native Image spends more |
| Other | -25.4 | |

Over all compiled Java code (5,465 M), spills are 10.7%, pending tests 9.3%, the frame pointer 8.7% and interface dispatch 5.7%. A pending test follows a method that itself calls something 64% of the time.

## Prototypes

Each was switched on alone in one compiler build.

| Variant | What it did |
| --- | --- |
| Fields | A field whose every store is `new C` or null holds `C` |
| No-throw | No pending test after a method that cannot leave an exception pending |
| No LICM | Cranelift's `enable_licm` off |

### Instructions

| Program | `main` M | Fields | No-throw | No LICM |
| --- | ---: | ---: | ---: | ---: |
| YAML loop | 6,839.1 | -5.0% | -0.9% | -4.0% |
| exp4j | 863.2 | -0.1% | -0.5% | -9.5% |
| `havlak` | 1,106.3 | -0.1% | -1.0% | -1.7% |
| `minimal-json` | 1,363.4 | -0.7% | -0.2% | -1.9% |
| `BenchLibrary print` | 7,767 | -0.2% | -3.3% | -7.4% |
| `BenchLibrary lock` | 4,081 | 0.0% | 0.0% | -29.4% |
| `BenchInterfaceCall table` | 8,276 | 0.0% | 0.0% | +16.9% |

### Time

| Case | `main` ms | Fields | No-throw | No LICM |
| --- | ---: | ---: | ---: | ---: |
| YAML loop | 532.1 | -4.1% | -0.1% | -4.0% |
| exp4j | 43.6 | +0.3% | -0.1% | -6.7% |
| `storage` | 40.3 | +0.7% | +1.2% | -7.4% |
| `BenchLibrary print` | 379.6 | +1.4% | -3.5% | -1.7% |
| `BenchLibrary lock` | 159.4 | -0.1% | -0.1% | -34.4% |
| `BenchInterfaceCall elements` | 212.0 | 0.0% | 0.0% | +17.5% |
| `BenchInterfaceCall table` | 458.4 | +1.7% | +3.8% | +13.8% |

- With fields and no-throw both on, interface dispatch in the five methods fell from 128.9 M to 27.8 M instructions.
- `table` with no-throw runs the same instructions as `main` and takes 4% more cycles, so its place in memory explains it.
- Switching LICM off is followed up in #545.
- Leaving out the frame pointer in methods with no call was not built. It could remove at most 141 M of 6,839 M instructions (2.1%).

## Not measured

- The other 81% of the gap between the two binaries.
- Which values Cranelift moves out of loops in the programs that gain with LICM off.
