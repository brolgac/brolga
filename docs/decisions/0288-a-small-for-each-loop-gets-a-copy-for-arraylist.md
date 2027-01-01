# 0288: A small for-each loop gets a copy for ArrayList

- Status: adopted
- Date: 2027-01-01
- Issue: #1290
- Extends: 0284

## Decision

`for (Integer x : list)` asks the list for an iterator and then calls `hasNext` and `next` for each element. When the compiler knows only that `list` is a `List`, a `Collection` or an `Iterable`, these are calls through an interface.

Now the compiler tests once, before the loop, whether the object is exactly an `ArrayList`. If it is, a copy of the loop runs that reads the elements directly and creates no iterator. Every other object, a subclass of `ArrayList` and null run the loop as it was.

**When a loop is copied.** All of this has to hold:

- It is an innermost loop in the program's own code, not in a library.
- The whole method has at most 45 operations, and the loop with the call of `iterator()` at most 20.
- The iterator is only used for `hasNext` and `next` in the loop. A loop that calls `remove`, or an iterator that is read after the loop, stays as it is.
- The calls in the loop aren't inside a `try` of the same method.

Each method gets at most one copy.

## Measured

Linux x86-64, one performance core of an Intel Core i9-13900HX. Cycles for one element, the median of seven runs, for lists of 1,000 `Integer` objects held as `List`.

| Kinds of list at the loop | Before | With the copy |
| --- | ---: | ---: |
| `ArrayList` | 13.18 | 3.69 |
| `ArrayList` and `List.copyOf` in turn | 18.05 | 13.25 |
| Five kinds in turn | 18.83 | 16.76 |

**The cost is a list of another kind that is very short.** These are cycles for a whole loop over one element:

| The list | Before | With the copy | OpenJDK 25 |
| --- | ---: | ---: | ---: |
| `ArrayList` | 37.4 | 12.0 | 5.2 |
| `List.copyOf` | 50.8 | 57.8 | 2.7 |
| `Arrays.asList` | 48.6 | 55.9 | 2.5 |
| `LinkedList` | 46.0 | 53.0 | 3.6 |
| `Collections.unmodifiableList` | 62.2 | 65.2 | 5.6 |

OpenJDK ran with one kind of list for each process, so it could compile the loop for that kind alone. With 100 elements, each of the four other kinds is within 1%.

| Compiling | Change in instructions |
| --- | ---: |
| hello world | +0.12% |
| nbody | +0.18% |
| exp4j | +0.07% |
| snakeyaml | +0.30% |

**Few programs have such a loop.** Of 29 benchmark programs, only `StreamBench` changes. It takes 5% fewer cycles and grows by 4 KB (0.3%).

## What was tried and not taken

- **A second copy for `List.of`.** It brings two kinds in turn to 10.55 cycles, but `ArrayList` alone goes from 3.69 to 4.17, and compiling snakeyaml takes 0.66% more.
- **Larger methods and loops** (200 and 40 operations). Compiling snakeyaml takes 1.6% more.
- **Three other ways to run the original loop.** With each of them, `Arrays.asList` with one element still took over 10% longer.

## What is given up

- The cost for short lists of other kinds.
- Loops in larger methods. A profile (#702) could say which of them are worth a copy, and for which kind of list.

## What would reopen it

Real programs in which most loops run over short lists of other kinds, a cheaper compile, or profiles.
