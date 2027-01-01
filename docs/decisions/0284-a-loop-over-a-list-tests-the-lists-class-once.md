# 0284: A loop over a list tests the list's class once

- Status: adopted
- Date: 2027-01-01
- Issue: #1253
- Extends: 0277

## Decision

`ArrayList` and the lists of `List.of` ask for their `get` and `size` to be copied into loops, as `HashMap.get` does (decision 0277, `@InlineOften`). A loop such as `for (int i = 0; i < list.size(); i++) sum += list.get(i);` makes both calls on the same list. Testing the list's class in front of each call would repeat the same question in every round.

So the compiler asks once, before the loop. It makes up to two copies of the loop:

- one for an `ArrayList`
- one for a list from `List.of`

Each copy reads the list directly. Every other kind of list, and null, runs the loop as it was.

**When a loop is copied.** All of this has to hold:

- It is an innermost loop.
- At least two calls in it ask for the same classes, on the same object.
- That object can't change while the loop runs.
- The loop has at most 40 operations.

The copies in one method have at most 160 operations together. A call that doesn't fit these rules gets the tests of decision 0277.

**The loop for every other kind of list** runs its first round separately. That round checks that the object really is a `List`, so the later rounds don't check it again.

## Measured

Linux x86-64, i9-13900HX, one core. Lists of 1,000 `Integer` objects. These are cycles for one element, the median of seven runs.

| The list, held as a `List` | Without the two annotations | With a test at each call | With one test before the loop |
| --- | ---: | ---: | ---: |
| `ArrayList` | 12.60 | 7.08 | 3.99 |
| `List.of` | 11.95 | 8.10 | 3.51 |
| `Arrays.asList`, which has no copy | 10.98 | 16.28 | 10.04 |
| The three in turn | 11.14 | 9.31 | 6.76 |

The same loop over a variable declared as `ArrayList` takes 3.43 cycles.

| Compiling | Change in instructions against no annotations |
| --- | ---: |
| hello world | 0.0% |
| nbody | 0.0% |
| exp4j | −0.2% |
| snakeyaml | +0.6% |

snakeyaml grows by 12 KB (0.3%), and the other three stay the same size.

## What was tried and not taken

- **A test at each call** made `Arrays.asList` 48% slower, because such a list fails both tests twice in every round.
- **The copied loops alone,** without the separate first round, left `Arrays.asList` at 12.6 to 13.0 cycles, slower than before.

## What is given up

- A loop that runs only a few times gains less, because the test and the first round come on top. That wasn't measured.
- `for (Object o : list)` doesn't change here. It calls an iterator. Decision 0288 covers small loops of that kind.

## What would reopen it

- A program with many short loops over lists that gets slower.
- A program that grows much because of the copies.
