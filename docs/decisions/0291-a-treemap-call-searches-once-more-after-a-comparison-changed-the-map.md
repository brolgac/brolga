# 0291: A TreeMap call searches once more after a comparison changed the map

- Status: adopted
- Date: 2027-01-01
- Issue: #1297

## Decision

A `TreeMap` compares keys with the program's own code, a `Comparator` or `compareTo`. That code can change the same map while a call is still searching. It is a mistake in the program, but the map must survive it.

A call that writes now searches first and writes only after its last comparison:

1. If no comparison changed the map, it writes at the position it found.
2. If one did, it forgets that position and searches the changed map once more.
3. If the map changes during the second search too, it throws a `ConcurrentModificationException` and writes nothing.

This holds for `put`, `remove`, `replace`, `compute`, `merge` and their relatives, for the start of a walk over a bounded view, for its two `poll` methods, and for `contains` and `remove` of the entry set. `TreeSet` uses a `TreeMap`, so it changes in the same way. `get` and the navigation methods only read, and stay as they were.

## Why

`put` changed the links of the tree on its way back from the search. When a comparison had removed entries meanwhile, `put` brought some of them back and lost others.

## Measured

A probe makes 4,038 calls in which a comparison changes the map. Before, 74 of them left a broken map and one never ended. Now none does.

The cost of `put` in instructions, on Linux x86-64, one performance core of an Intel Core i9-13900HX:

| Keys | Entries | A new key | A key that is present |
| --- | ---: | ---: | ---: |
| `Integer` | 16 | +7.8% | -47% |
| `Integer` | 1,024 | +5.9% | -62% |
| `Integer` | 100,000 | +4.9% | -66% |
| `String` | 16 | +5.5% | -35% |
| `String` | 1,024 | +3.8% | -48% |
| `String` | 100,000 | +2.9% | -51% |

A new key probably costs more because the call walks down the tree a second time to insert it, and a present key less because the call no longer rebuilds the links on its way back. Neither was measured by itself.

## What was left out

- **Going on from the nearest keys found so far.** That kept more of the results the same as on OpenJDK. It added about 370 lines to the class, and a new key cost as much.
- **One check at the end of the search inside the old `put`.** A new key took 6.3% to 7.8% more instructions.
- **A limit on the steps of a search.** A comparator that rearranges the map at every comparison can keep a search going for ever. A limit would end it, but it would cost every `get` 3.5% to 7.6%.

## What is given up

After such a change, the result is that of the changed map, and it can differ from OpenJDK's. For example, a `put` during which a comparison clears the map stores its key.

## What would reopen it

A real program that depends on the other result, or a cheaper way to insert after a search.
