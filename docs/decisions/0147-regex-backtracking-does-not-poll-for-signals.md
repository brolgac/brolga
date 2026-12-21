# 0147: Regex backtracking does not add a signal poll

- Status: declined
- Date: 2026-12-16
- Kind of never: use a program-written `CharSequence` whose `charAt` runs on the backtracking path when prompt signal handling is required.

## Decision

Do not add a signal poll inside the regular-expression engine for issue 298. A match that backtracks for a long time over library-owned text, including `String`, can delay a shutdown hook until the match returns. The status page keeps that difference. A program-written `CharSequence` is a narrower workaround: calls from the engine into its `charAt` enter program code, where the existing signal poll runs. This is a choice the program author must make and does not make every regex search interruptible.

## Context

The proposed outermost backtrack checkpoint did not meet the issue's property that all written state is reachable only from the search's frames. A retained `Matcher` owns a `RegexMachine` whose registers, undo data, stack and end/region fields are on the object. A hook can read some fields or start another search on the same matcher. `Matcher` documents concurrent use as unsafe, but a poll inside a nested lookaround could expose widened region bounds when transparent bounds are enabled. The design therefore required a marked outermost checkpoint, read by compiler poll placement, its compile check, the runtime frame check and no-switch analysis. The no-switch mark is currently a proof check and test input, not a way to keep loads across calls (decision 0127); omitting the new checkpoint from it would make those proofs and tests unsound.

A library caller audit initially flagged `UnixPath.names()` inside the process-wide, non-nesting signal holds adopted in decision 0146. Review found that `String.split("/")` takes a literal-character path and does not enter the regex engine, so this was not a demonstrated hold violation and no path rewrite was required. A future poll design would still need to check every caller against such holds, add a hooked caller fixture and benchmark the new poll. The matcher-state property remains unmet, and the marked checkpoint and its checks would exceed decision 0004's regex timebox for a gap with no affected user program recorded. No #298 product code or performance prototype was built.

## Evidence

On main `9ef35c8`, an OpenJDK 25 probe registered a hook, printed `ready`, matched `(a|aa)+\1c` and `(?:a*)*\1c` against 40 `a` characters and a final `d`, then received SIGTERM 0.7 seconds after `ready`. OpenJDK printed `hook` and exited 143 in a reported 0.02–0.03 seconds with either a `String` or a program-written `CharSequence`. Optimized and unoptimized native builds did the same with the program-written sequence. With a `String`, the optimized native build printed no hook and had not exited after five seconds; the probe killed it. A separate plain `RegexSignal` probe also needed SIGKILL after three seconds natively where the JVM exited 143 promptly.

The `CharSequence` result depends on the engine calling its program-written `charAt` while it backtracks. It does not cover a `String`, `StringBuilder`, `CharBuffer`, the library's own scanner text, or an engine path that does not read text. The JIT (`--run`) and GC stress modes were not probed. The caller and hold assessment came from source inspection, not an implemented poll. A cost bar of 3% match time in hook programs was proposed in the design, but no cost was measured because the change was declined before implementation.

## What is given up

A shutdown hook can still wait behind a hostile regex match on library-owned text, unlike on the JVM. The workaround requires program code to wrap the input and a backtracking path that calls `charAt`. A program that cannot arrange that must use a JVM for prompt interruption of this case.

## What would reopen it

A real program whose stop is delayed long enough to matter and cannot use the `CharSequence` workaround. Any new design must preserve visible matcher state, account for every library caller and decision 0146's signal holds, prove no-switch analysis correct, and meet a cost bar set before measurement.
