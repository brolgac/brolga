# 0292: Joining strings with `+` passes only the values that vary

- Status: adopted
- Date: 2027-01-01
- Issue: #1175

## Decision

An expression such as `"id=" + id + ", name=" + name + ", n=" + n` is one call to the runtime. Until now, the program passed every piece to that call, the constant text too.

Four things change:

1. **Three values with constant text around them get a call of their own.** It covers expressions of four to seven pieces in which three are strings or integers and the rest is constant. The program passes the three values, and the constant text lies ready in the binary.
2. **Three short forms have a path of their own:** two strings, a string and an integer, and two strings with one character between them. The character can be a `char` value or constant text, as in `key + "=" + value`.
3. **The result takes a free piece of memory directly** when one is at hand. The strings are only registered with the garbage collector when a collection can really happen.
4. **Numbers are written two digits at a time**, and short strings are copied without a call to the C library.

Expressions with a `float` or `double`, and those with other numbers of values, keep the general path. They gain from the last two points, except for the `float` and `double` digits themselves.

## Measured

Linux x86-64, one performance core of an Intel Core i9-13900HX, OpenJDK 25 with its serial collector. Nanoseconds for one text, the median of three runs.

| Expression | Before | Now | OpenJDK 25 |
| --- | ---: | ---: | ---: |
| two strings | 15.7 | 10.8 | 9.9 |
| three strings with constant text | 40.0 | 17.4 | 16.7 |
| three integers with constant text | 37.9 | 16.8 | 11.9 |
| strings and numbers mixed | 53.2 | 28.9 | 22.6 |
| a text that grows with `+=` in several steps | 61.3 | 43.7 | 28.0 |

Cycles for one text of the short forms, the median of nine runs:

| Expression | Before | Now |
| --- | ---: | ---: |
| `"Hello " + s` | 55.7 | 38.4 |
| `"n=" + i` | 58.5 | 43.7 |
| `a + c + b`, with a `char` in the middle | 65.5 | 44.7 |
| `k + "=" + v` | 75.4 | 44.1 |
| `"<" + s + ">"` | 72.7 | 63.9 |
| `i + "/" + j` | 84.7 | 73.8 |

A request handler, one of our benchmarks, grows by 4 KB. Hello World and the shop server keep their size. Compiling four measured programs takes no more instructions than before.

## What was left out

- **A path for each number of pieces from four to seven.** It saved 1% to 6% of the time and made Hello World 12 KB larger.
- **Copying the whole path into each caller.** Three integers went down to 15.5 ns, but two of the measured programs grew by 4 KB each.
- **Joining the steps of a `+=` chain in the compiler.** It needs proof that nobody uses the texts in between.

## What is given up

- A measured request handler takes 0.5% more cycles, with 0.9% fewer instructions.
- Three integers still take 1.4 times as long as on OpenJDK, and a growing text 1.6 times.

## What would reopen it

A shorter path for integers that doesn't make the binary larger.
