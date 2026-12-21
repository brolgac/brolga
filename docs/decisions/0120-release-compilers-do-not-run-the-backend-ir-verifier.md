# 0120: A release compiler does not run the backend's IR verifier

- Status: adopted
- Date: 2026-12-13

## Decision

A compiler built for release does not run Cranelift's IR verifier on the code it generates. A compiler built with debug assertions always runs it, which covers every `cargo test` build. The option `--verify-codegen` turns it on for one compile of a release compiler, and the fuzzer, the corpus run, the `jtreg` runner, the status-page probes, the release probes and the random-distribution run all pass it (issue 256).

## Context

Cranelift's `enable_verifier` setting is on by default, and its own documentation describes it as useful during development. It checked every function in every build and cost about a fifth of all compile instructions. Compile time is a feature (principle 2), and the check finds faults in the compiler, never in a user's program.

Principle 8 says a miscompile must not be able to hide. The verifier is what would catch the code generator handing the backend malformed IR, so removing it from the shipped compiler is safe only while every build made for verification still runs it.

## The options weighed

- Keep it on everywhere. Declined: 18% to 21% of compile instructions for a check of our own code, on every user build.
- Turn it off everywhere. Declined: nothing would then catch malformed IR before a release.
- Off in release compilers, on in every verification build, one diagnostic option. Adopted.

## Evidence

Measured by the implementer on one machine (i9-13900HX), release compiler, the budget programs, instructions counted by `scripts/compile_budget.py`:

| Program | Before | After | Change |
| --- | --- | --- | --- |
| hello | 2,420,823,587 | 1,979,582,525 | -18.2% |
| gateway | 8,194,938,336 | 6,580,466,241 | -19.7% |
| exp4j | 4,332,839,860 | 3,481,724,204 | -19.6% |
| nbody-1 | 6,609,925,954 | 5,240,668,668 | -20.7% |

- Wall time, one release compiler with the option off and on, `hyperfine -N -w 3 -r 30` pinned to one core: off saves 11.8% to 13.7% on the same four programs.
- Executables are byte-identical with the verifier on and off, ahead of time and through the JIT. A differential test holds this, and a second holds that the JIT cache keeps one entry per setting.
- A review planted a signature mismatch in a generated function. The release compiler accepted it by default and refused it with `--verify-codegen`, exit status 1, naming the function.
- The review listed every place a code generator is built and every part of `just verify`. All test builds verify. Three validation scripts that compile with the release compiler had lost the check, and now pass the option.
- Precedent: Wasmtime turns the same verifier off unless asked, and `rustc` verifies LLVM IR only under `-Z verify-llvm-ir`.

## What is given up

- A user's build no longer fails loudly on malformed IR from our code generator. Such a fault now shows as a wrong program or a backend panic, unless a test, fuzz, corpus or probe build reached the same shape first.
- A new script that compiles programs with the release compiler for verification must pass `--verify-codegen`. Scripts that measure the shipped compiler must not.
- `scripts/compile_budget.py` now fails a count more than twice the margin under its recorded entry. The entries for the two rented machine types predate this change and fail there until recorded again.

## What would reopen it

- A miscompile in a release that the verifier would have refused and no verification build reached.
- A backend change that makes the verifier cheap enough to leave on.
