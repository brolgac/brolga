# 0079: `equals` is asked of the argument, as the JVM asks it, except on five paths where that costs speed

- Status: adopted
- Date: 2026-12-09

## Decision

The bundled collections and maps ask `argument.equals(element)` wherever the JVM does, method by method, as a probe with one-sided `equals` objects shows it (issue 99). The JDK documents `Objects.equals(o, e)` for these methods, and the imported and written classes had mostly asked the stored element.

On five paths the JVM's call pattern is not copied, because copying it made ordinary programs slower and the API documentation permits either pattern:

- `AbstractSet.removeAll` at equal sizes walks the argument, as before. The JVM walks the set. The documentation's two sentences cover "this set has fewer elements" and "the specified collection has fewer elements" and say nothing about a tie.
- `Collections.disjoint` of two sets walks the smaller. The JVM walks the second.
- A `ConcurrentHashMap` key or entry view smaller than the argument of `removeAll` walks itself. The JVM walks the argument.
- `ConcurrentHashMap.keySet().equals(set)` checks one direction. The JVM checks both.
- `HashMap` and `LinkedHashMap` `entrySet().contains` does not ask the stored key a second time.

`Properties` is also left as it was. It asks the stored key and value where the JVM asks the argument.

The fixture `EqualsReceiver` pins the matched behaviour, including call order that the documentation does not promise, such as how `Set.of(x, y)` asks its two elements.

## Evidence

Measured on the reference machine, one core, release builds of `8da5081` and the change, instruction counts by `perf stat` and time by `hyperfine`, with equal checksums from the JVM and both builds.

- The matched paths are equal or faster: `ArrayList.contains` 6.6% to 7.4% fewer instructions, `indexOf` and `remove` unchanged, and no measured program slower.
- The probe of 14,405 lines differs from the JVM on 5,440 lines on `8da5081` and on 1,189 with the change.
- What copying the JVM cost on the five paths:

| Path | Cost of matching |
| --- | --- |
| `HashSet.removeAll(list)`, 100 elements each | 21 times the wall time; quadratic, 173 times the instructions at 1,000 each |
| `disjoint(set of 10, set of 10,000)` | 450 times the instructions |
| `ConcurrentHashMap.keySet().removeAll(set of 10,000)`, 10 keys | 470 times |
| `ConcurrentHashMap.keySet().equals(set)`, 1,000 keys | +101% |
| `HashMap.entrySet().contains` | +29% |

- `ConcurrentHashMap.equals` walks with the snapshotting traversal at a cost of 2.2%, so a map argument whose `get` inserts cannot extend the loop.
- Reverting each of the 66 library hunks alone fails the fixture for 61; the other five do not compile alone.
- No OpenJDK source was read. Expected values came from the probe on OpenJDK 25 and the API documentation.

## What is given up

- On the five paths, which object is asked differs from the JVM. With a one-sided `equals` the result can differ too.
- Two differences show with ordinary `equals`, and both behave as before this change. A set holding `null` asked to `removeAll` a same-sized list without it returns `false` where the JVM throws `NullPointerException`, and the mirror case throws where the JVM returns `false`. A small `ConcurrentHashMap` view asked to `removeAll` a list containing `null` returns `false` where the JVM throws, and with a `TreeSet` of another key type it throws `ClassCastException` where the JVM returns `false`.
- `Properties` differs from the JVM on the 11 probed operations when a key or value has a one-sided `equals`. Matching it needs a hook in `Hashtable`, which puts a virtual call on every `Hashtable.get`.
- `disjoint` costs about 320 more instructions a call for its new null, empty and type checks.
- Fixture rows that pin undocumented call order can fail on a later JDK build with no change here. They are then re-read against the documentation and dropped if it does not bind them.
- Asking the argument puts its `equals` between a lookup and the removal that follows. `HashMap.remove(key, value)`, the `HashMap` and `LinkedHashMap` entry-set `remove` and `ConcurrentHashMap.remove(key, value)` therefore skip the unlink when that call already removed the mapping, and return `true`. The guard costs 1.5% and 0.8% more instructions on the two `HashMap` paths, with no difference in wall time over 30 runs. Only the `ConcurrentHashMap` case has a fixture row, because the JVM ends the `HashMap` cases with a size of -1. Five such paths were checked, not every place where the argument's `equals` now runs.

## What would reopen it

- A program or surveyed library whose result depends on one of the five paths or on `Properties`.
- A way to match the JVM's walk on a size tie without the quadratic case, such as choosing by the argument's type.
