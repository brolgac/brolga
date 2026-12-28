# 0257: Without a setting, the heap is at most three quarters of the machine's memory

- Status: adopted (replaces 0087, amends 0234)
- Date: 2026-12-28
- Issue: #1056

## Decision

Every program has a maximum heap, unless the system doesn't say how much memory it has. When no option, environment variable or container limit sets one, it is three quarters of the machine's memory. A program that needs more gets an `OutOfMemoryError`. `Runtime.maxMemory()` returns that maximum.

Decision 0087 had no default, because the JVM's quarter exists so that a JVM shares a machine politely, and whoever needs a limit can set one. Two things are different now:

- **A cache needs something to shrink against.** `SoftReference` (#1014) keeps entries while there is room. Without a maximum nothing says when the room ends, and a rule for soft references alone would treat them differently from every other object.
- **Linux doesn't refuse memory in time.** It hands out more than it has and then ends the program without an error that the program could handle.

The JVM's quarter is still not copied. A game or a desktop application may take most of its machine, and a small tool never comes near the limit. Three quarters leaves the rest for the program's own code, stacks and native memory, for files the system caches and for other programs. A program that has a machine to itself sets its own maximum.

A container's limit keeps its own rule (0234). The machine's memory is read when the container's limit is, at the first collection or at the first question about memory, so a small program reads neither.

## Evidence

Release builds of the same programs with the runtime before and after, on one pinned core:

| Program | Instructions | Peak memory |
| --- | --- | --- |
| Hello World | no difference beyond the spread between runs, the same file size | the same |
| two million objects in one array, collected 40 times | -0.02% | the same |
| many small trees beside a large one | +0.01% | the same |
| text in a map | no difference | the same |
| four million boxed numbers in lists | +0.3% | the same |
| 6,000 arrays of 100 to 999 KiB | +1.8%, which is about 70 for each array | the same |

The time didn't change measurably for any of them. The arrays cost more because a heap with a maximum checks each new one against it.

**The collector's worklist stays between collections** when it takes at most a sixteenth of the room that is left. A heap with a maximum used to drop it each time, so that a small heap had more room for objects. With a maximum in every program, each collection would have had to grow it again. A refused allocation still drops it.

## What is given up

- A program that used more than three quarters of the machine now ends with an `OutOfMemoryError` unless it sets a maximum.
- It is one number for every machine. On a small one the quarter that is left can be too little for a large program's native memory, and on a big one it is more than anybody needs.
- The heap can still push other programs out of memory when they use more than a quarter themselves.

## What would reopen it

A program that is killed below its default maximum, or one that has to set a maximum only because of this default.
