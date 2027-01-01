# 0281: A program for Linux fills in the addresses in its own tables

- Status: adopted
- Date: 2026-12-31
- Issue: #1034

## Decision

A program contains tables that point at its methods and at other tables, such as the one a virtual call reads. Each pointer is an address, and the system decides only at the start where the program lies in memory. So somebody has to fill the addresses in.

- **Before,** the system's loader did that. For each address it needs an entry of 24 bytes in the file.
- **Now** the program does it itself, as the first thing in `main`. In place of each address, the file holds the distance from there to the target, which the linker knows. A map with one bit for every 8 bytes of the tables says where the distances are.
- **The tables stay protected.** The loader makes them read-only before `main` starts. The program makes them writable, fills the addresses in, and makes them read-only again before it does anything else.
- **All tables with addresses lie in one block,** so that one map can describe them. The linker can only keep or drop the whole block. So the compiler finds out which tables the program uses, and leaves the others outside, where the linker drops them as before.

This holds for Linux on x86-64 and ARM. The formats of macOS and Windows already need far less than 24 bytes for an address.

## Evidence

Measured on 2026-12-31 on Linux x86-64, with the default options.

| Program | Before | Now | Size | Cycles to run |
| --- | ---: | ---: | ---: | ---: |
| A JSON example with avaje-jsonb | 6,276,264 | 5,629,096 | −10.3% | not measured |
| snakeyaml | 4,242,712 | 3,788,056 | −10.7% | −0.5% |
| kanzi | 4,102,816 | 3,787,424 | −7.7% | +0.6% |
| The HTTP server of our benchmark | 3,059,040 | 2,682,208 | −12.3% | not measured |
| nbody | 1,517,376 | 1,423,168 | −6.2% | 0.0% |
| exp4j | 1,373,832 | 1,242,760 | −9.5% | +0.1% |
| minimal-json | 1,165,312 | 1,079,296 | −7.4% | −0.4% |
| havlak | 992,800 | 931,360 | −6.2% | +0.3% |
| storage | 882,208 | 828,960 | −6.0% | −0.8% |
| fannkuchredux | 878,112 | 824,864 | −6.1% | 0.0% |
| orbit | 816,672 | 767,520 | −6.0% | 0.0% |
| Hello world | 751,136 | 701,984 | −6.5% | not measured |

Every program prints the same as before. Hello world needs about as many cycles to start as before, in the program and in the system together.

## What is given up

- **The compiler repeats some work of the linker.** It follows the references from `main` to find the tables in use. It also keeps all data of the program in memory until every method is compiled.
- **The tables are writable for a moment at the start.** At that point the program has one thread and has read no input.

## Alternatives

- **The packed format of the system's loader (`DT_RELR`).** It's about as small, but it needs glibc 2.36 on the system that runs the program. Ubuntu 22.04 has 2.35.
- **Tables with 4-byte distances that are never turned into addresses.** That would also halve the tables, but every virtual call would need one more instruction.

## What would reopen it

- brolga no longer supports systems with a glibc older than 2.36. Then the loader's packed format does the same with less code of our own.
