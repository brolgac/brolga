# 0033: Throwing and collecting need nothing from the Rust heap

- Status: adopted
- Date: 2026-12-06

## Decision

No path from a failed check to a pending exception, and no collection, depends on the Rust allocator granting memory.

- Marking: a push the allocator refuses leaves the object marked and sets an overflow flag. After the roots are traced, the collector walks the heap in address order, traces the children of every marked object, and repeats while the flag is set. Each pass marks at least one new object or ends, so passes are bounded by the number of live objects.
- The slab list keeps room for every cushion block: a power of two of at least 32 entries.
- The frame table decodes fallibly. When the first throw comes before the first collection and decoding is refused, the exception gets an empty backtrace and decoding is retried at the next capture.
- `Double.parseDouble` copies inputs of up to 64 bytes to the stack; a longer input copies to the heap fallibly.
- Built-in exception messages are formatted twice, a count and then a write into a string from the reserve, and the backtrace is written straight into its `long[]`.

## Evidence

- A test allocator that refuses on demand; each fix has a unit test that aborts when the fix is reverted. The marking test refuses every push over a 300-node list laid out so each pass marks one node.
- `SystemMemoryLimit` under `ulimit -v 64000` prints what the JVM prints in 20 runs of 20; before, it aborted in 20 of 20.
- Marking loop, reference machine, one session: 305,065,820 user instructions against 306,977,211 before (−0.6%). Two earlier shapes cost +13.2% and +1.9%; the difference was inlining of the trace step and a second capacity check in `Vec::push`.
- `parseDouble` loop −25% time. hello's start-up instructions unchanged within 150.
- Compile budget on the reference machine: identical to main on all four programs.

## Given up

- A program that exhausts memory before its first collection can see an exception with an empty stack trace.
- 512 bytes for the slab list before a program needs them.
- The paths are tested with the refusing allocator in unit tests, not from a compiled Java program: a fixture cannot make the allocator refuse at one chosen moment.

## What would reopen it

- A moving collector: the overflow rescan relies on objects staying where they are.
- A cushion of more than 16 blocks, which outgrows the slab list's reserved room.
