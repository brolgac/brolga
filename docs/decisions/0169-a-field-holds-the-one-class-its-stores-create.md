# 0169: A field holds the one class its stores create

- Status: adopted, with three other savings in small methods declined
- Date: 2026-12-22

## Decision

A reference field whose every store is `null` or a new object of one class holds that class or null (`opt/exact_fields.rs`). A call on such a field goes straight to its method, and a type check on it is decided at build time. Each use leaves a mark that a build with proof checks tests.

The runtime's own writes to fields are listed, and tests that read the runtime's sources hold it to the list (`docs/agents/recipes.md`).

Three other costs in small methods stay (issue 513):

| Kept | What removing it gave | Why it stays |
| --- | --- | --- |
| The test for a pending exception after a call that can't leave one | YAML -0.9% instructions and -0.1% time, `BenchLibrary print` -3.5% time, `BenchInterfaceCall table` +3.8% time | A small, uneven gain for a second calling rule between compiler and runtime |
| The frame pointer in methods that call nothing | Not built. At most 2.1% of the YAML program's instructions | The collector walks the stack by frame pointers |
| Moving constant work out of loops | `BenchLibrary lock` -34% time, `storage` and exp4j -7%, but `BenchInterfaceCall elements` +17% and `table` +14% | Two large losses beside the gains. Issue 545 looks for a way to keep both |

## Evidence

- Measured on one core of one machine, base `d33f38c`, medians, equal outputs. YAML runs 5.0% fewer instructions in 4.4% less time, with 344 fields proven. exp4j, `havlak`, `minimal-json` and `storage` change by 0.7% or less in time. The compiler runs between 0.6% fewer and 0.2% more instructions, and no measured program's `.text` grows.
- The three prototypes were measured on `1121897` (`docs/research/2026-12-21-yaml-loop-machine-code.md`).
- An independent review looked for a writer the analysis misses, and for a use that loses a check. It found neither. Nine attack programs gave OpenJDK 25's output unoptimized, optimized, with proof checks and under `--run`. Facts planted wrong on purpose ended a build with proof checks at a call, a cast, an `instanceof`, a receiver check and an array store.
- The full `just verify` passed on `1b5c4a9`.

## What is given up

- **`BenchLibrary table` takes about 6% longer**, and nobody knows why. Its hot code is the same byte for byte, and so are its instruction count and cache and branch misses. The time goes to fetching instructions. Moving the whole program by a block of padding doesn't change it.
- `BenchLibrary buffer` and `print` take 1.5% to 4% longer. Undoing the move of their hottest code removes most of that, and the rest is unexplained.
- A field set from a factory method, a constructor parameter or another field gets no fact.
- The source scans know the spellings the runtime uses today. A new way to write a field could pass them.

## What would reopen it

- A second way to write a field, such as `VarHandle`, a field updater or reflection. The analysis would have to count it.
- For the pending exception test, a program that spends a large share of its time in it.
- For the frame pointer, a stack walk that doesn't need it.
