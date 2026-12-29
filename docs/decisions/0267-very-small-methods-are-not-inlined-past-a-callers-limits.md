# 0267: Very small methods are not inlined past a caller's limits

- Status: declined
- Date: 2026-12-29
- Issue: #1075

## Decision

A method takes in at most 16 calls and grows to at most 400 operations. Once it has reached a limit, its remaining calls stay calls, also when the called method is only a few operations long, such as a getter.

## What was tried

After the last round of inlining, a second pass took in very small methods without branches at the calls that run often, up to 400 more operations a caller.

The test program is a game: 1,300 game seconds without a screen, on one core of an i9-13900HX. The result was the same number in every run. The last column covers game seconds 200 to 1,300, when the match is in full swing.

| Called methods | Rounds | Instructions, whole run | Processor cycles, whole run | Cycles, later part |
| --- | ---: | ---: | ---: | ---: |
| under 8 operations | 5 | 1.9% fewer | 0.4% more | not measured |
| under 6 operations | 8 | 0.9% fewer | 0.3% fewer | 0.4% fewer |

Under 12 operations gave the same as under 8. Compiling took at most 0.27% more instructions. Doing it at every call and not only at those that run often took up to 1.2% more.

The rows give the median of the rounds. A change like this was to be kept from 0.5% fewer cycles on. The saved instructions save next to no time, and why wasn't measured.

## What is given up

A small method called from a full caller costs a call each time it runs.

## What would reopen it

A program in which such a call shows up in a profile, or a processor on which it does.
