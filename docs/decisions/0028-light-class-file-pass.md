# 0028: No light pass over unreached class files

- Status: declined
- Date: 2026-12-06

## Decision

Every class file in the input is still parsed in full. A light pass that reads only the header and constant pool, and parses a method body on first reach, is not built. The cheaper per-class costs it was meant to remove were removed directly instead.

## Evidence

Compile instructions on the reference machine. The bound is from callgrind, full library against a library cut to the classes each binary keeps (97 and 183 of 863), same output. The measured rows are instructions retired against main `632122a`.

| Figure | hello | gateway |
| --- | ---: | ---: |
| Bound: cost of unreached library classes | 327.4 M (12.4%) | 269.5 M (2.9%) |
| Symbol mangling without a `format!` per byte, each symbol built once | 111.2 M (3.7%) | 137.1 M (1.4%) |
| Not freeing the lifted program, IR context and layout when the CLI exits | 78.4 M (2.6%) | 180.4 M (1.8%) |
| Left for a light pass, upper bound | 40.8 M (1.4%) | 33.6 M (0.3%) |

- With three smaller fixes (service search with `memchr`, no clone of member lists, a map for intrinsic lookup) the adopted changes total −7.7% on hello and −3.5% on the gateway, and every one leaves all ten binaries byte-identical.
- The light pass is size M. It adds an exact opcode walk for the initializer-order scan and full parses of the 87 library classes that host lambdas.
- Skipping the lambda scan for classes without an `invokedynamic` constant was also declined: it would hide today's error for a bad bootstrap index at a non-lambda site.

## Given up

- At most 1.4% of hello's compile and 0.3% of the gateway's.
- A class the program never loads, whose method body the class-file parser rejects, still fails the whole compile. On the JVM such a program runs.

## What would reopen it

- A user or corpus program that fails to compile because of a malformed class it never loads.
- The full parse of unreached classes measuring above 2% of a budget program.
- Front-end parsing becoming a larger share of compile time, for example with a much larger library.
