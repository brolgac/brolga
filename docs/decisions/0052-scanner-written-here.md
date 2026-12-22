# 0052: `java.util.Scanner` is written here, not imported

- Status: adopted
- Date: 2026-12-07

## Decision

`java.util.Scanner` and `InputMismatchException` are in `jstdlib/`, written for this project. This is the stated exception to "start from TeaVM": the pinned TeaVM checkout (`96bc6bd`) has no `Scanner`.

## Evidence

- A search of the pinned checkout for `TScanner` and `Scanner` under `classlib/src/main/java/org/teavm/classlib/java/util/` found no file.
- The specification is the JDK API documentation and eight probe programs run on OpenJDK 25, kept in `tests/probes/Scanner*.java`. OpenJDK's source was not opened. The implementer's report lists what each probe settled: number forms, messages, line separators, delimiter rules, behaviour at end of input and after `close`.
- The class run on the JVM under another package name gives the JDK's output on every Scanner fixture.
- Fixtures `ScannerNumbers`, `ScannerTokens`, `ScannerEndOfInput`, `ScannerStdin`, `ScannerPrompt` and `GuessingGame` match OpenJDK 25. The last two run on pipes, where each input line is sent only after its prompt appears, so a prompt held back by buffering fails the test.
- A program that never sets a delimiter does not link the regex engine: the default delimiter is scanned with `Character.isWhitespace`. The release game binary has no regex symbols.
- Full verify: 12 parts pass.
- Searches and streams are settled by the fixtures `ScannerMatch`, `ScannerFind`, `ScannerRadix`, `ScannerStreams`, `ScannerSources` and `ScannerWaits`. The last runs on pipes.
- Failed reads, kept answers, streams read in part and input in pieces are settled by `ScannerFailedRead`, `ScannerRemembered`, `ScannerStreamUse` and `ScannerChunks`. A program that ran this class and OpenJDK's side by side on random texts and calls found no difference in over a million texts for each of three seeds, apart from the group count below. Its texts are too short to fill a buffer.
- Over 200,000 lines of ten integers, a token loop runs 17.7% fewer instructions than before, a number loop 26.8% fewer, and a line loop 10.4% fewer (one core, median of five).

## What is given up

- Nothing in `java.util.Scanner`'s public members is missing. Under a locale the library has no number data for, reading a number written with separators throws. `match()` after a number method has a `groupCount()` of 0. Its positions count from the start of the input, so they differ from OpenJDK's once OpenJDK's buffer of 1,024 characters has dropped input.
- A program that reads tokens, lines or numbers is larger than before the search methods, because each read records what `match()` and a later `next` need. `ScannerStdin` grows from 1,607,104 to 1,635,776 bytes, and `GuessingGame` from 1,537,520 to 1,549,808.
- Once a `findAll` stream has had to read more input, the `next` that follows a `hasNext` may answer otherwise than on OpenJDK, because the two buffers make room at different points. The documentation promises neither answer. Matching it would mean copying how OpenJDK's buffer fills and grows, so it is not done.
- Numbers are read in the US English forms, in any radix from 2 to 36. The scanner takes the machine's format locale, as OpenJDK does, and `useLocale(Locale.US)` reads the US forms on any machine.
- A delimiter with lookahead can end a token on input that more input would have changed. Not probed.
- A token loop over a regex delimiter rescans from the token start after each read.

## What would reopen it

- TeaVM gaining a `Scanner`, which would be compared with this one before any change.
- Number data for more locales, which would end the exception for numbers with separators.
