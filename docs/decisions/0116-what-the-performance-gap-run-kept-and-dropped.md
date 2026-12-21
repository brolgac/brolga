# 0116: What the performance-gap run kept, and three variants it dropped

- Status: adopted
- Date: 2026-12-13

## Decision

Issue 229 landed the measured gains from a run that compared built programs with GraalVM Native Image, one increment at a time. Kept:

1. A direct `char[]` copy for string building and an inline clear for arrays of run-time length.
2. An inline fast path for `System.arraycopy`, and string concatenation that formats a leading `float` or `double` without the generic path.
3. Late inlining: in the last inlining round a small leaf method (at most 16 ops and 2 blocks) is inlined behind a `java.null_check` op that stays at the call site.

Dropped, each measured alone (principle 5):

- **Concatenation without the literal prefix.** The fast path for a leading `float` or `double` also takes the literal text before it. A variant that handled only the bare number was simpler and is not used.
- **A countdown loop for short reads in `StringReader`.**
- **Null-check elimination that learns from `java.null_check`.**

## Evidence

Measured on one machine and one pinned core per comparison (`taskset -c 8 hyperfine -N -w 3 -r 30`), with output checksums equal to the JVM's.

- Late inlining: `pulse` 370.5 → 238.6 ms (−36%); interface calls with a receiver check 28% to 34% faster and a call on a parameter 44% faster (`BenchInterfaceCall`); `havlak` −3.5%, `storage` −3.2%, `minimal-json` −1.6%; `orbit` and itable dispatch unchanged. No measurable compile cost on the four budget programs; binaries the same size or one page smaller. This more than returns what the receiver check of decision 0115 cost.
- Inlining checked calls in the first round, in place of the last, cost `havlak` 13% and 16% more instructions in the gap run, which is why only the last round does it.
- Leading-float concatenation: `orbit` 1823 → 1427 ms (−21.7%). The variant without the prefix left `orbit-prefix` (`"at " + px + " " + py`) at 1823 ms where the kept form reaches 1427 ms, and changed nothing else.
- `StringReader` countdown: `minimal-json` 83.8 → 80.2 ms, and the adverse control `read8` (many 8-character reads) 101.7 → 113.7 ms, with 10.5% more instructions.
- Null-check elimination follow-on: byte-identical binaries for nine of twelve programs; `havlak` −0.06%, `minimal-json` −0.12% and the gateway −0.001% instructions. The pass runs before each inlining round, so a receiver already known non-null never gets the check.
- An outside review of late inlining ran null receivers in loops, on one branch, after a throwing call and with a previously loaded field against JDK 25 in every build configuration, and planted a load moved above the check to confirm the tests catch it. It found no defect; its probe is the fixture `InlinedNullReceivers`.

## What is given up

- A program whose strings begin with a number and no literal gains nothing from the dropped concatenation variant, because the kept form already covers it.
- `minimal-json` keeps about 4% that the countdown loop would have won, in exchange for not slowing programs that read a few characters at a time.
- A repeated `java.null_check` of one receiver stays, and scalar replacement treats a `java.null_check` of an allocation as an escape.
- A call inside `try` is still not inlined.

## What would reopen it

- A real program dominated by short `StringReader` reads of one known size, measured with a control for the other sizes.
- A hot loop that dereferences a checked receiver again after the inlined call, or an allocation that escapes only through `java.null_check`.
- Inlining across `try` when a program shows the cost.
