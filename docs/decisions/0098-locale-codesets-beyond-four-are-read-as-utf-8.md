# 0098: A locale codeset other than ASCII, ISO-8859-1, ISO-8859-15 and UTF-8 is read as UTF-8

- Status: declined (use this instead: a UTF-8 locale, or an explicit charset in the program)
- Date: 2026-12-11

## Decision

The locale's codeset decides how program arguments, `System.out`, `System.err` and file names are converted. Four codesets are honoured: US-ASCII, ISO-8859-1, ISO-8859-15 and UTF-8. Under any other codeset the runtime converts as UTF-8, and the status page says so. No further codeset is added until a program needs one and a machine has its locale installed.

## Context

Issue 177 named the hazard: a machine in an ISO-8859-15 locale showed U+FFFD for the euro sign. ISO-8859-15 was added in that change. Decision 0060 puts charsets beyond the shipped ones out of scope for 0.1.

## Evidence

- OpenJDK 25 was probed under `LC_ALL=en_US.ISO-8859-15` on a build host. `native.encoding`, `sun.jnu.encoding` and `stdout.encoding` are `ISO-8859-15`, and `file.encoding` stays `UTF-8`. Arguments decode all 256 bytes, eight of them differently from ISO-8859-1. The streams print `?` for an unmappable character, and `Path.of` throws `InvalidPathException` for one.
- `iso_8859_15_charset_matches_openjdk`, `iso_8859_15_locale_encodes_streams_and_file_names_as_openjdk_does` and the extended `program_arguments_match_openjdk` compare with the JVM. All three failed before the change. The two locale tests print `SKIP locale` on a machine without the locale.
- Only that locale is installed on the build hosts. A mapping table for any other codeset would be typed from memory, with no probe to check it (principle 7).
- Compile time, in instructions retired on the budget's four programs, `main` against each design:

  | Design | hello | gateway | exp4j | nbody-1 |
  | --- | --- | --- | --- | --- |
  | A charset class of its own, found by name | +7.5% | +1.9% | +3.7% | +2.7%, over the budget |
  | A class of its own, referenced directly | +4.8% | +1.4% | +2.7% | +1.7% |
  | The existing single-byte charset class with one more table (adopted) | +1.0% | +0.2% | +0.6% | +0.4% |

  A charset class with a dozen methods made reachable from `System` raised hello's compile from 2.338 G to 2.513 G instructions. Most of that is what the class makes reachable in turn (encoders, results, buffers): one more reachable method by itself costs 0.8 to 2.4 million instructions (issue 200). Each further codeset must use the shared class for that reason.

## What is given up

- A program run under, say, an ISO-8859-2 or windows-1252 locale sees U+FFFD for bytes that are not valid UTF-8 in its arguments, and writes UTF-8 to a terminal that expects something else. The JVM converts by the locale.
- Every program pays about 1% of compile time on the smallest program for ISO-8859-15, whether or not it runs in that locale.

## What would reopen it

A program or a corpus entry that needs a specific codeset, on a machine where that locale is installed so the JVM can be probed. The new codeset is then one more table in the shared single-byte class, or a measured case for a multi-byte one.
