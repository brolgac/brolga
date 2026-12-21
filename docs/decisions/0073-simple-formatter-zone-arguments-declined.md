# 0073: `SimpleFormatter` does not format its date argument with the default zone

- Status: declined
- Date: 2026-12-08

## Decision

`java.util.logging.SimpleFormatter` keeps formatting log times with the C library's offset. A custom format that prints the date argument whole (`%1$s`) or its zone name (`%1$tZ`, `%1$tc`) does not match the JVM: `%1$s` prints `null`, and a format using `%tZ` falls back to the default format. The fix was written, matched the JVM, and was removed.

## Evidence

`SimpleFormatter.format` is reachable from every program that logs, so whatever it names is linked into all of them. Measured on a program with one `Logger.info` call, stripped binary bytes and instructions retired by the release compiler:

| Variant | Binary bytes | Compile instructions |
| --- | ---: | ---: |
| Today's formatter | 7,439,024 | 12.88e9 |
| Fix as written (`ZonedDateTime` and `TimeZone`) | 9,514,504 (+28%) | 22.88e9 (+78%) |
| Lightest that still names the zone (default zone ID and name table) | 8,741,768 (+18%) | 18.38e9 (+43%) |
| Zone ID only | 8,555,840 (+15%) | 17.85e9 (+39%) |

The defect is low severity: it needs a custom `java.util.logging.SimpleFormatter.format` property that uses one of those arguments.

## What is given up

- Programs that set such a format get different log lines than on the JVM.
- The gap has no status probe; it is named here and in the triage report only.

## What would reopen it

- A way to make the formatter's zone use reachable only when the configured format asks for it, so programs with the default format pay nothing.
- The default zone lookup becoming cheap for other reasons (the 40 KB cost in decision 0062 is the same dependency).
- A surveyed library or a reported program that depends on these arguments.
