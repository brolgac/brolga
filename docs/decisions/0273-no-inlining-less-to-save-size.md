# 0273: The default build doesn't inline less to save size

- Status: declined
- Date: 2026-12-30
- Issue: #1034

## Decision

The inline limits stay as they are. Thirteen variants of rules that inline less were built, and none is adopted. They fall into five groups:

- where every path ends in a throw,
- in class initializers,
- where a call isn't known to run often,
- by size, everywhere or outside loops,
- for the methods of `StringBuilder` that append or insert.

A smaller program at the price of speed would be an optimization level of its own, and not the default.

## Evidence

Measured on 2026-12-30 at a2ed4a1f with 113 runs of the programs in `tests/benchmarks`. The variants that saved too little weren't run. The table has a choice of the rest. The numbers are user instructions, the smallest of three runs. `ReadOne` is a program that reads one JSON object with a library, 6.26 MB.

| Rule | `ReadOne` | Runs more than 1% slower | Worst |
| --- | ---: | ---: | ---: |
| Before a throw, methods over 4 operations | -205 KB | 2 | +1.4% |
| In class initializers | -45 KB | not run | |
| Not known to run often, over 4 operations | -963 KB | 49 | +55% |
| Not known to run often, over 16 | -614 KB | 27 | +55% |
| Everywhere, over 16 | -1,159 KB | 71 | +260% |
| Outside loops, by the size of the inlined code, over 100 operations | -434 KB | 3 | +3.9% |
| The same, over 150 | -176 KB | 0 | |

- **The rule before a throw came closest.** It changes which registers a loop uses, although it leaves the loop's own code alone. A loop that only parses JSON took 8.6% more instructions and 5.5% more cycles.
- **"Not known to run often" is no safe sign that code is cold.** The analysis doesn't follow interface calls, so a method that a loop calls through an interface counts as rarely run.
- **The last rule slowed nothing,** but it saves 2.8%, less than the 200 KB set beforehand as worth a rule. The limits between 100 and 150 weren't searched, because a limit tuned on these programs would fit only them.

## What is given up

200 KB of a program that reads JSON, and up to 1.2 MB with a rule that slows many programs.

## What would reopen it

- The analysis of what runs often follows interface calls.
- Leaving a call on a path that throws no longer changes the registers of the loop around it.
- An optimization level for small programs.
