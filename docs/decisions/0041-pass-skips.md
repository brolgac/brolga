# 0041: Passes skip functions they cannot change and reuse dominator trees; four related savings are not built

- Status: adopted, four candidates not built
- Amended: 2026-12-07, dominator-tree cache adopted; sharing it with IR verification not built
- Date: 2026-12-06

## Decision

Local promotion returns at once in a function with no local load or store. The bounds-check pass returns at once in a function with no array access that lacks an in-bounds proof. The compile budget was re-recorded on purpose.

Not built: skipping the third null-check run, running the second inlining round only on functions the first changed, and verifying only changed functions.

A function's dominator tree is reused while its reachable blocks and edges are unchanged (`opt/domtree.rs`). The cache key is the whole snapshot of reachable blocks with their ordered successors, compared in full, and the tree is computed from that snapshot alone. Builds with debug assertions recompute the tree on every reuse and panic on a difference. The compile budget was re-recorded on purpose. Not built: letting pliron's IR verification use the cached tree.

## Evidence

A survey on `fe142e8` measured each optimizer pass with callgrind on hello and the gateway, and counted the functions in which the pass changed nothing. Percentages are of the release compile, hello then gateway.

- The two skips together with nothing else: −1.52%, −2.02%, −1.52% and −1.24% compile instructions on hello, gateway, exp4j and nbody-1 against `69b1e23`.
- 174 programs (164 corpus programs and the ten benchmarks) compiled with both compilers in release and trap builds: no difference in exit code, binary, optimizer statistics or check JSON, on two successive mains.
- New budget entries on the reference CPU: hello 2,571,018,699; gateway 8,355,880,115; exp4j 4,528,807,447; nbody-1 6,626,836,844. The Neoverse-V2 entry was left, which only gives it slack.
- The type-check pass and local promotion after scalar replacement already skip (decisions 0039 and 0038).

### Dominator-tree cache (2026-12-07)

- The survey found the tree built about 16 times per function, with the CFG unchanged between builds 89% to 90% of the time, at 6.1% / 7.3% of the compile.
- Compile instructions against `97f85ee`: hello −2.90%, gateway −3.40%, exp4j −3.03%, nbody-1 −3.18%.
- 176 programs (174 compile) in release and trap builds, with optimizer statistics and check JSON: no difference against `754ed77`.
- Mutation: a lookup by entry block alone failed 218 of 230 differential tests, and all 506 compiler panics were the recheck.
- Cost: the compiler's peak resident memory on the gateway rises 2.2 MB (1.6%), from holding one snapshot and tree per function until lowering ends.
- New budget entries on the reference CPU: hello 2,496,009,863; gateway 8,069,567,940; exp4j 4,390,608,172; nbody-1 6,416,078,514.

## Not built

- **Third null-check run** (2.3% / 2.5%, it changed nothing in either program). No test on a function's operations is sound, and skipping unchanged functions is unsound because callee facts change (15 and 50 functions at the second run). It needs dependency tracking, size M to L.
- **Second inlining round on changed functions and their callers** (0.3% to 0.4%), size M.
- **Verifying only changed functions** (0.01% / 0.03%). A release compile verifies each function three times, after lifting, after the optimizer and after lowering, 7.1% / 7.9% in all. Lowering rewrites every function and nearly every function is changed by some pass, so there is nothing to skip. The three checks stay under design principle 8.
- **IR verification using the cached tree** (its dominance walk is 2.9% / 3.2% of the compile). pliron 0.20.0 builds its own dominance information inside `verify_op`, so sharing needs a change to pliron. Beyond that cost, verification would then check the optimizer's output with the optimizer's own dominator code. The independent check is worth more than the 3% (design principle 8).
- Measured at about zero and dropped: a devirtualization skip. Scalar replacement is 0.2% in total. Load elimination has no sound cheap test.

## What would reopen it

- The null-check run: a dependency record between functions built for another reason, such as incremental compilation.
- Verification using the cached tree: a second, independently written dominator computation that the cache could be checked against in every build, so that sharing would not remove the only independent check.
