# 0140: `ConcurrentSkipListMap` and `ConcurrentSkipListSet` are this library's own, over a balanced search tree

- Status: adopted
- Date: 2026-12-15

## Decision

`ConcurrentNavigableMap`, `ConcurrentSkipListMap` and `ConcurrentSkipListSet` are written for this project. The mappings live in one package-private class, `java.util.concurrent.SortedEntries`, which is a search tree and not a skip list. Each node has a priority that is no lower than its children's, and parent links. `SortedRange` is the map between two bounds in either order, and the whole map, every sub-map, every descending map and every view of a view is one of these over the same tree. `SortedKeys` is a range's key set.

- A node is linked or unlinked with no call into program code in between. A removed node loses its value and its links in one step. A null value marks a removed node, which works because null values are refused.
- A search keeps the nearest node found on each side of the key. After a comparison that changed the tree it goes on from the uppermost node between those two, found by parent links with no comparison. When more comparisons were made after a change than the tree has nodes, it falls back to the plain descent.
- A walk stands on a node. From a node still in the tree it steps by links, and from a removed one it searches for the nearest key beyond it.
- A view removes a mapping after a test only if the key still has an equal value when the test has returned. This holds for `removeIf`, `removeAll`, `retainAll` and `remove(Object)` on the values and the entry set, through every range, descending view and sequenced view.
- The priorities come from one fixed sequence per tree, so one sequence of calls builds one tree in every run and every build.
- `ConcurrentMap.replaceAll`, which `ConcurrentHashMap` inherits, reads the value from the map after a failed `replace` and leaves a key that has none.

## Why

Issue 341. The pinned TeaVM checkout has none of the three types. The imported `TreeMap` counts modifications and throws, which is the opposite of what these classes promise.

The API documentation promises the behaviour and an expected logarithmic cost. It does not promise a skip list. A tree with parent links lets a search go on after a comparison changed the tree without starting again, and a search that started again from the root never returned from `get` under a comparator that toggled another key on every call.

Every Java thread runs on one OS thread and switches only at waits and at entries into program code (decisions 0090 and 0135). Nothing in these classes waits, so each method is whole except at a comparator, an `equals`, a `toString`, a function or an argument's iterator.

The fixed priority sequence follows the rule that two builds of one program behave the same.

## Evidence

- Fixtures `SkipListMethods`, `SkipListCallbacks` and `SkipListThreads` match OpenJDK 25 in the unoptimized build, the optimized build and the JIT run. `SkipListMethods` runs 6,000 seeded rounds of changes beside a `TreeMap` with iterators left open. JVM repeats gave one output each: 80 runs of `SkipListCallbacks`, 25 of `SkipListMethods` and 80 of `SkipListThreads`.
- An outside review with JVM probes (pull request 355) examined insertion, removal, rotation and search under a comparator that removes the compared key, removes its parent, inserts a neighbour, clears the map or lets another thread do so. It found no stale parent link, no duplicate, no cycle and no lost entry.
- The same review found that a view's `removeIf` tested a copy and then removed by key, so `{1=old}` with a test that let another thread put `1=keep` ended empty where the JVM keeps `keep`. `SkipListCallbacks` now has 37 cases with the tested key changed, for the map, a range and the descending map, all matching OpenJDK 25.
- The review counted comparisons for 10,000 keys. Rising integers took 80,938 to build and at most 34 for a `get`. Keys chosen from the priority sequence took 25,026,452 to build and up to 10,000 for a `get`.
- A node is five references and an `int`, 56 bytes with the object header and 64 with the collector's header.
- A million rising puts took 1.2 s against 3.9 s for this library's `TreeMap`, and a million random gets 2.6 s against 1.9 s, on a runtime with debug assertions.
- Test fixtures `SkipListWithoutTasks` and `SortedWithoutSkipList` check that a program without threads links no scheduler and that a program using `TreeMap` links none of these classes. Both must exit 0 on the JVM.

## What is given up

- A caller who chooses each key from the priority sequence can make the tree a list. The sequence is fixed and the same for every tree, so it can be known in advance. The documentation promises an expected cost and no worst case.
- The JVM's own `removeAll` and `retainAll` on these views remove a value that was put in during the test. This library keeps it. The status row lists this among six differences, with fixture `SkipListDifferences`.
- The set declares `removeFirst` and `removeLast` itself and they do not call a subclass's `pollFirst` or `pollLast`. `NavigableSet` describes its default as calling them.
- A spliterator's estimate for the whole map is the map's size now, whatever it has already given. For a part of the map it is unknown.
- 64 bytes a mapping before the key and the value.
- The speed of a `get` is behind `TreeMap`'s here and far behind the JVM's.

## What would reopen it

- Keys that come from outside the program's trust, above all from a network peer (the 0.2 milestone, sockets). The answer then is a priority sequence seeded per process, which gives up the same tree in every run, or a tree with a worst-case bound.
- Real OS threads (the 0.4 and 0.5 milestones). The tree relies on a method being whole between its calls into program code.
- A program that relies on the JVM's `removeAll` or `retainAll` outcome, or on a subclass's `pollFirst` being called by `removeFirst`.
- A measured cost of lookups in a program that matters.
