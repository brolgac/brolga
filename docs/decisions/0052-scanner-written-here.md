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

## What is given up

- `findInLine`, `findWithinHorizon`, `skip`, `findAll`, `tokens`, radixes other than ten, `useLocale`, `locale`, `nextBigInteger`, `nextBigDecimal`, the `File` and `Path` constructors and `toString` are missing members. A program that calls one gets a compile finding (status probe `ScannerUnsupported`).
- Numbers use the US English forms whatever the environment, like the rest of the library. Under a German locale the JVM reads `1.000,5`; this reads `1,000.5`. No such locale was installed to probe.
- A delimiter with lookahead can end a token on input that more input would have changed. Not probed.
- No benchmark. A token loop over a regex delimiter rescans from the token start after each read.

## What would reopen it

- TeaVM gaining a `Scanner`, which would be compared with this one before any change.
- A corpus program that needs one of the missing members.
