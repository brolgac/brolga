# 0270: A local variable that shares its slot becomes a value

- Status: adopted
- Date: 2026-12-29
- Issue: #1142

## Decision

`javac` numbers local variables with slots, and gives a slot to the next variable once the first one is out of scope. Until now a slot with more than one store stayed in memory, unless one store reached all its reads. The compiler then didn't know what the variable held. An example is a loop over a list inside another loop: when its iterator shares a slot with a variable of an earlier loop, each `hasNext` and `next` was a call through a table.

Before the first pass that turns slots into values, `opt/slot_webs.rs` now gives each independent life of such a slot a number of its own. The later passes stay as they are, and see variables with one store each.

The first life keeps the old number. So slot 0 is still `this`, and a parameter still has the slot it arrives in.

`opt/cha.rs`, which turns calls through a table into direct calls, now also follows an object through blocks that only hand it on. It takes at most 32 such steps, and only from a block with one predecessor that ends in a plain jump.

## How a wrong split is noticed

A read that gets another variable's value would be a silent error, so each split is checked in every build, release builds included. The check walks the changed code from the start and notes for each slot which store came last on every path. Each read must see exactly the slot it names. It works from the operations and not from what the split wrote down about them. A mistake stops the compiler.

Unit tests plant a read of the wrong life, a store to the wrong life, a forgotten store, a forgotten read, and a `long` that overlaps a split slot. The check finds each.

## Limits

- Only slots that are read as references are split, and never a slot that holds a `long` or a `double`, or the one after it.
- The work is bounded: with S slots, B blocks and E edges, a method is left alone when (B + E) × S is more than four times its number of operations.

## Evidence

One core of an i9-13900HX, seven runs each in turns, median. The results are the same as on the JVM in all runs.

| Program | Before | After | OpenJDK 25 |
| --- | ---: | ---: | ---: |
| Lists inside lists, per lookup | 508.5 ns | 418.2 ns | 358.2 ns |
| Frame loop of the voxel demo, per step | 466.5 µs | 431.5 µs | 255.9 µs |
| `HashMap`, walking the entries | 493.4 ms | 480.7 ms | 517.8 ms |
| `HashMap.get` | 284.6 ms | 279.7 ms | 332.7 ms |
| `LinkedHashMap` as a cache | 815.5 ms | 830.7 ms | 642.2 ms |
| HTTP shop without the network, per request | 11.36 µs | 11.34 µs | 7.14 µs |

On the cache made of a `LinkedHashMap`, the time got 1.9% longer. The program runs as many instructions as before, and the compiled code of every function it runs is the same, except for seven temporary registers in `main`. The difference stayed when those were exchanged in both directions, and also when the loop was moved. What differs is where the functions lie in memory. That this costs the 1.9% is likely and not proven.

Compiling takes 0.09% more instructions for hello world, 0.41% for SnakeYAML, 0.09% for exp4j and 0.83% for nbody. Hello world keeps its size.

## Also tried

Moving the null check of a value out of a loop when the loop needs it anyway changed nothing that could be measured: 508.22 and 508.23 ns per lookup. It was dropped. It would come back if moving such a check also let a load or a bounds check leave the loop.

## What would reopen it

A program that the check stops, or a slowdown that remains when the code's position in memory is ruled out.
