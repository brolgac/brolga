# 0289: A TreeMap without a comparator tests for Integer and String keys

- Status: adopted
- Date: 2027-01-01
- Issue: #1252

## Decision

A `TreeMap` that was made without a comparator orders its keys by their own `compareTo`. Until now, each comparison made two calls through an interface: one to a comparator for the natural order, and from there one to `compareTo`.

Three things change:

1. **The map calls `compareTo` itself.** In front of the call it tests whether the key is an `Integer` or a `String`. For these two, the compiler copies the comparison into the search.
2. **The search is copied into `get`.**
3. **`String.compareTo` compares four characters at once** when both strings have 8 characters or more. Every program that compares strings gains from this, not only a `TreeMap`.

`TreeSet` uses a `TreeMap`, so it changes in the same way.

## Measured

Linux x86-64, one performance core of an Intel Core i9-13900HX. One lookup of a key that is present, among 1,024 keys.

| Keys | Instructions before | Now | OpenJDK 25 | Cycles before | Now | OpenJDK 25 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `Integer` | 880 | 401 | 209 | 305 | 209 | 99 |
| `String` | 2,424 | 970 | 940 | 581 | 265 | 455 |
| `Long` | 867 | 684 | 208 | 286 | 290 | 113 |
| a record | 913 | 730 | 225 | 269 | 287 | 197 |

Cycles are the median of five runs.

`put` takes 5% to 42% fewer instructions. Going through all entries costs the same as before.

**What gets slower**

- Looking up a record among 1,024 keys takes 7% more cycles, and a `Long` 1%, although both run fewer instructions. With 16 or 100,000 keys, both are faster than before.
- `put` of `Long` or record keys into a map of 16 takes 4% more cycles.

The two tests in front of the call may be the cause. That isn't shown.

**Compiling:** a program with a `TreeMap` takes 2.2% to 4.6% more instructions and grows by 4 to 12 KB. A program without one stays the same size.

## What was tried and not taken

- **Tests that the compiler adds by itself** (decision 0277): 528 instructions for an `Integer`, against 434 with the tests written in the library.
- **One test for `Integer` in front of the whole search:** 301 instructions for an `Integer`, but 3% to 9% more for every other key.
- **A third test, for `Long`:** 458 instead of 717 instructions for a `Long`, and up to 39 more for the others. Programs with a `TreeMap` take another 1.2% to compile.
- **The same tests for sorting and `PriorityQueue`.** Sorting `Integer` objects takes 13% fewer instructions and a `PriorityQueue` 36% fewer, but programs without a `TreeMap` grow too. That is a change of its own.

## What is given up

- `Long` and record keys would be faster with a direct call and no tests in front of it.
- A `ClassCastException` for a key of the wrong class can lack the line for `Integer.compareTo` or `String.compareTo` in its stack trace. Its class and message stay the same.

## What would reopen it

A program in which `Long` keys, or the sorting of boxed numbers, take a large share of the time.
