# 0175: A build reports every gap its code can reach, whatever the optimizer removes

- Status: adopted
- Date: 2026-12-22

## Decision

A build looks for unsupported uses after it has worked out which code can run, and before the optimizer starts. It reports all of them and stops. The default build, `--opt-java=off`, `--run` and the reachable `--check` name the same gaps in the same order.

Principle 1 in `AGENTS.md` says so in general: a setting may not change whether a program builds, or which unsupported uses it reports. The owner chose this over letting a build pass when the optimizer happens to remove the unsupported call.

## Context

Until now, lowering reported a gap when it met one, and it runs after the optimizer. So a program with an unsupported call in a `catch` block that can never run built by default, and was refused with `--opt-java=off` and by `--check` (issue 567). A change to the optimizer could make a program stop building.

## Options

| Option | Why, or why not |
| --- | --- |
| Walk the reached code once before the optimizer | Chosen. One place asks each operation whether it is supported |
| Accept what the optimizer removes | Whether a program builds would depend on what a proof happens to reach |
| Let each pass record the gaps it deletes | Every pass that removes code would have to take part, and one that forgets hides a gap |

## Evidence

Instructions of a whole compile, the linker included, against the same branch without the change. Measured on one core of a machine with nothing else running, the lowest of 3, and 3 rounds agreed.

| Program | Before | After | Change |
| --- | ---: | ---: | ---: |
| hello | 1,801.8M | 1,805.1M | +0.18% |
| snakeyaml-engine | 19,790M | 19,847M | +0.29% |
| nbody-1 | 5,046.0M | 5,056.9M | +0.22% |

- Programs that build give the same bytes as before.
- No program of the corpus and no benchmark stops building. Two new fixtures do, and they were written for this.
- One test compares the four ways of checking over every fixture that has a gap.

## What is given up

- A program whose only unsupported use the optimizer would remove no longer builds.
- 0.2% to 0.3% of the instructions of a compile. The walk resolves each name, and lowering resolves it again.
- A refused build can print a long list, where it printed one gap.

## What would reopen it

A cost well above these figures. The walk could then keep its answers for lowering, at the price that each operation has to say what its answer depends on.
