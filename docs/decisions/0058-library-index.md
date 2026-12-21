# 0058: A library index, so a compile parses only the library classes it reaches

- Status: adopted
- Date: 2026-12-07
- Reopens: 0028

## Decision

`--build-stdlib` writes an index, `.brolgac-index`, beside the built library. It holds, per class, the file's path, size and hash and its `ClassFacts`: everything the frontend reads from a class file before reachability. A compile against a library folder (`--stdlib` or the default folder) decodes the index, builds metadata from it, and reads, checks and parses a library class file only when one of its method bodies is lifted. A library passed as loose class bytes, as the tests pass it, is parsed in full as before.

Decision 0028 declined a lighter form of this when parsing unreached classes cost 1.4% of hello. Its reopening condition was 2%; with 1,093 library classes the cost was 4.2%.

## Evidence

Instructions retired, the build host (i9-13900HX), main against the branch in one session, smallest of nine runs each.

| Program | Full parse | Index | Change |
| --- | ---: | ---: | ---: |
| hello | 2,566,653,624 | 2,424,952,383 | −5.52% |
| gateway | 8,206,875,337 | 8,080,351,466 | −1.54% |
| exp4j | 4,466,274,901 | 4,328,157,201 | −3.09% |
| nbody-1 | 6,505,999,252 | 6,378,720,672 | −1.96% |

- The design note's upper bound, a library cut to the 97 classes hello uses, was 9.63%, and its estimate for the index was 6.4%. The shortfall: decoding the index costs 29.0M instructions, not the estimated 17M; metadata, lambda names and class declarations are still built for every class; and reading, hashing and parsing the reached classes costs 29.6M.
- Output is unchanged: 210 of 210 executables (the four budget programs and 206 fixtures) are byte-identical between main's full parse and the index through the same command line, and a test in `just verify` compares index against full parse in one compiler (about 5 s).
- The facts read back from the index equal a fresh extraction for all 1,093 classes (round-trip test).
- The budget entries for hello, exp4j and nbody-1 were re-recorded downward with this change. The gateway's entry was kept.

## Staleness

- **Compiler key.** The index header carries a hash of the frontend crate's sources, its manifest and build script, and the class-file parser's lock entry. An index written by another build is refused; the default folder is rebuilt. A rebuild after editing one frontend source changed the key, and restoring the file restored it. There is no format version: the key covers the file that defines the format.
- **Per-class check.** A class file is compared with its recorded size and hash when first read. A missing or changed file stops the compile and names the class and the folder.
- **No fallback.** A missing, stale or damaged index stops the compile. A `--stdlib` folder without an index is refused with a message that says to build one.
- Planted cases are tested through the command line: a changed reached class, a deleted one, a wrong key, and an edited unreached class (which compiles; see below).

## What is given up

- **An edit to a library class file the program does not reach is not seen.** Its record still fixes class numbering. The library folder is the compiler's own artifact; the `--stdlib` help says so.
- **No checksum over the index itself.** A damaged byte inside a stored string would decode. A checksum would cost about as much as the decode.
- A `--stdlib` folder must come from `--build-stdlib`, in every mode including `--check`.
- A second path, the decode, that must stay equal to extraction; the round-trip test holds it there. A new fact read from class files needs the format extended, which the encoders' exhaustive destructuring turns into a compile error until done.
- Every frontend edit makes existing library folders stale.
- Work that still grows with the library: the decode, building metadata from every class's facts, and layout and optimizer tables over every class, because interface ids and subtype intervals are numbered over the whole library (0027).

## What would reopen it

- The decode or the metadata build becoming a measurable share of a budget program again. The next levers, both unmeasured, are lazy member lists in the decode and creating declaration ops for library classes on first use.
- A need to compile against a library folder that the compiler did not build.
