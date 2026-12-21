# 0115: A use of a declared interface type needs a proof or a run-time check

- Status: adopted
- Date: 2026-12-12

## Decision

No stage of the compiler acts on the declared interface type of a value. Every `invokeinterface`, and every `invokespecial` inside an interface, is preceded by a `java.check_receiver` op, emitted by the lifter and by lambda bodies. The check is removed only by a checked fact:

- `type_check` erases it when a `new`, `checkcast`, `instanceof` or a verifier-trusted class bound proves the receiver (decision 0104's rule for what counts as checked). A proof check stays for `--trap-proofs`.
- Scalar replacement erases it for an exact allocation that implements the interface.
- Lowering drops it when the call that follows dispatches through the itable, because the lookup itself throws.
- Otherwise the generated code tests the receiver's class id against the id ranges of the instantiated implementers and calls the runtime on a miss. With more than four ranges it always calls the runtime.

A receiver that fails gets what the JVM gives: `IncompatibleClassChangeError` for `invokeinterface`, `IllegalAccessError` for `invokespecial` in an interface, after the arguments are evaluated and after the null check. IR verification (`opt/receiver_check.rs`) rejects a devirtualized interface call that no check or proof check dominates, so a pass that drops the check cannot go unnoticed (principle 8). The class-initializer purity analysis applies the same rule to array stores (`safe_array_store` requires `verifier_trusts`).

This extends decision 0104, which made the rule for casts, `instanceof` and array stores in `type_check`, to dispatch and to every other consumer of a declared type.

## Context

The JVM verifier treats a value of declared interface type as `Object` (JVMS 4.10.1.2). Class files compiled against different versions of a type can therefore pass an object that does not implement the interface to `invokeinterface`, and every class still verifies. The JVM throws at the call. Issue 240, found while writing a release probe for issue 113: with one implementer left, the optimizer turned the interface call into a direct call of that implementer's method on the other object. 0.0.3 and the 0.0.4 candidate ended with SIGSEGV where the JVM throws `IncompatibleClassChangeError`. Two audits, the implementer's and an outside one, listed the sites:

| Site | Trusted | On `main` |
| --- | --- | --- |
| `opt/cha.rs`, one implementer | direct call | wrong class's method, SIGSEGV |
| `opt/cha.rs`, no implementer | "receiver is always null" | default method runs |
| `lowering/calls.rs` `classify_interface` | private, `Object` and `getClass` methods | succeeds on a non-implementer, in every build mode |
| `jrt_itable_lookup` | entry always found | runtime panic (issue 113) |
| `indy.rs` lambda bodies | as the lifter | as the lifter |
| `invokespecial` in an interface | any receiver | private method runs |
| `class_init.rs` `safe_array_store` | stored value's declared type | program dies at startup |

The compiler also panicked on one fixture (`opt/escape.rs`), for the same cause.

## The options weighed

1. **A check before every use, removed by proof (adopted).** Correct by construction at each site, verified in the IR, and the cost falls only where no proof exists.
2. **Stop devirtualizing interface calls.** This closes the first two sites and leaves the others. It costs every interface call the itable lookup: 688 ms against 192 ms on the benchmark below.
3. **A whole-program proof that every value flowing to an interface-typed place implements the interface.** This would remove nearly all run-time cost. It is a new analysis over fields, parameters, returns and arrays, and too large to hold a release for. It is the follow-up, on top of option 1.
4. **Refuse at build time a program whose class files disagree.** The compiler cannot see the disagreement: every class is valid alone, and the mismatch exists only in which object reaches which call.

## Evidence

- Six new tests in `crates/brolgac/tests/differential/optimizer.rs`, with staged fixtures under `tests/fixtures/staged/` and a hand-built class; all six fail on `main` and pass in ahead-of-time builds with the optimizer on and off and under `--run`.
- Order and messages were probed on JDK 25: arguments, then `NullPointerException`, then `IncompatibleClassChangeError`. The fixtures compare complete output and stack traces.
- An outside review tried to break each way a check is erased, the inline range test, the verification pass and the transforms that copy or move calls, and found no defect. It confirmed that classes the runtime creates are roots of the instantiated set and that array ids start after every class id, so no object can fall inside a range it does not belong to. It confirmed the `safe_array_store` defect by removing the fix. Its one finding, a missing test that the verification pass is wired into the optimizer, was added.
- Cost, measured on one machine in one session (`taskset -c 8 hyperfine -N -w 3`, 200 M calls, outputs identical):

| Call shape | Before ms | After ms | Added per call |
| --- | --- | --- | --- |
| Devirtualized, receiver a parameter | 192.3 | 191.0 | 0 |
| Itable dispatch | 688.4 | 687.7 | 0 |
| Devirtualized, receiver a field | 197.5 | 267.5 | 0.35 ns |
| Devirtualized, receiver an array element | 238.4 | 298.9 | 0.30 ns |
| Default method, one range | 238.2 | 294.9 | 0.28 ns |
| Default method, more than four ranges | 237.6 | 530.8 | 1.47 ns |

- Checks by outcome: hello 77 erased by proof, 3 folded into a lookup, 20 emitted; gateway 269 and 15 erased, 244 folded, 15 emitted; exp4j 107 erased, 61 folded, 4 emitted. No site in these three needs more than four ranges. `--opt-stats` is identical before and after.
- Compile instructions rise 0.8% to 1.3%; binaries grow 8 to 12 KB.

## What is given up

- Up to 0.35 ns on a devirtualized interface call whose receiver cannot be proven, and 1.5 ns where the implementers need more than four id ranges. The loops measured do little but call, so this is near the worst case.
- About 1% of compile time and 8 to 12 KB of binary.
- The check is not hoisted out of loops.

## What would reopen it

- A real program that spends measurable time in the check, or has a hot site with more than four ranges: build the whole-program proof (option 3), fields first, then parameters and returns.
- A proof that `this` inside an instance method needs no check, which would remove checks in default methods at no analysis cost.

## Amendment, 2026-12-12: an interface the program lacks (issue 246)

The first version of the change made the compiler panic on a reachable call through an interface the build lacks, where the release before gave an unresolved-method finding; the release's jtreg run caught it within hours. A receiver check of an absent interface is never proven by `type_check` (every type is its own subtype, so the facts alone would have proved it) and emits nothing in lowering, because the call after it names the same interface and is reported. The one call that still builds is `getClass` through an absent interface, as before the change: it reads only the object header, and its differences from the JVM (`NullPointerException` where the JVM throws `NoClassDefFoundError`, and no `IncompatibleClassChangeError`) are the ones decision 0063 already accepts for class files that do not match. Evidence: 484 probe rows across build, optimizer off, `--trap-proofs`, `--run` and the check modes give the earlier release's answer, 135 of which panicked before the fix; fixtures in `check_mode.rs` and `differential/language.rs`. The lesson for a brief: a change that adds an op before every call of a kind names "a type the build lacks" among its cases.

## Amendment, 2026-12-13: the whole-program proof was measured and not built (issue 245)

Counted on top of late inlining (decision 0116), by where the receiver of each emitted check comes from:

| Receiver comes from | hello (20) | gateway (15) | exp4j (4) |
| --- | --- | --- | --- |
| `this` | 0 | 0 | 0 |
| Instance field | 0 | 1 | 0 |
| Static field | 9 | 2 | 0 |
| Parameter | 3 | 7 | 1 |
| Call result, local or block argument | 8 | 5 | 3 |

A proof for `this` would remove no emitted check. A proof for fields would remove nine in hello, all on two static maps used for charset errors, and none in the gateway, exp4j or `BenchInterfaceCall` (whose field is stored from an array element). With every check erased, which is unsound and was a throwaway build, the benchmark's hot shapes gain 0.35 to 1.9 ns per call, so the cost exists only where a check is hot, and no real program measured has such a site. Neither step was built. Not measured: the run time of the three programs with checks erased. The `this` argument is written down in the implementer's report and holds for every entry found. Reopen with a real program that has a hot emitted check; the count table says to start with parameters and call results, not fields.

