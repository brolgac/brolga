# 0164: A build always starts from the beginning

- Status: declined
- Date: 2026-12-19

## Decision

`brolgac` has no incremental build. Every build compiles all the code the program can reach. A build tool skips the whole build when no input changed, which is safe because the same input gives the same bytes.

## Why

- The optimizer acts on facts about the whole program, such as a field that is never written again or an interface with one implementation. One changed line can end such a fact and change the code of a method far away.
- Reusing a method's code safely needs a record of every fact the optimizer used for it. A fact missing from that record is a miscompile that no clean build shows (principle 8).
- Caching only the last step saves little. Machine code generation is 1.1 s of a 3.7 s Kanzi build, and the optimizer would still run each time (decision 0072 found the same for the test build).
- Full builds are short. The longest in the Native Image comparison are apgdiff at 4.2 s, YAML at 3.2 s and Kanzi at 3.0 s.

## What we do instead

- Generate machine code on several cores (issue 490, after 0.1).
- `--opt-java=off` builds Kanzi in 1.9 s instead of 3.7 s, and changes no behaviour (principle 1).

## What would reopen it

A real program whose build takes more than 5 seconds once machine code is generated on several cores. No application in the corpus with more than 1,000 methods builds yet, so this has not been tested on a large program.
