# 0151: Date and time text refuses a locale script the build has no data for

- Status: adopted
- Date: 2026-12-16
- Kind of never: not a "never". Use a locale without the script, or a JVM, until the data exists.

## Decision

Each row of date and time data in the library belongs to one script, or to none. A locale uses a row only when it names no script or names the row's. Otherwise an operation that needs an item of that row, such as a full month name or a localized date style, throws `UnsupportedOperationException` with the locale's name. An item whose every value a probe shows to be equal on the JVM keeps working for that locale. Numbers, `Scanner`, currency, ISO formatters and numeric patterns are not affected.

Time zone names follow a plainer rule. For such a locale, every route that formats or parses a zone's name throws, whatever the zone and the input: patterns `z`, `zzzz`, `v` and `vvvv`, legacy `z` and `zzzz`, the names legacy `Z` and `ZZZZ` accept when parsing, `TimeZone.getDisplayName`, `DateFormatSymbols.getZoneStrings`, and stock symbols of such a locale given to another formatter. Zone names a caller sets with `setZoneStrings` are used as the JVM uses them, with the limit in the amendment below (#385). Zone IDs, numeric offsets, the `UTC` and `GMT` IDs, and a localized offset that already matched are kept. Every other locale behaves exactly as before.

## Context

`Locale.forLanguageTag("en-Dsrt-US")` names English in the Deseret script. The JVM has no such data and gives its root text, `2024 Mar 11`. This build ignored the script and gave American English text, `March 11, 2024`, and parsed it too (#369). The result was a wrong answer that nothing reported.

The API documentation does not say which text a locale without data gets, so both a refusal and the JVM's text are within it.

## Options

| Option | Why not, or why |
| --- | --- |
| Give the JVM's text for these locales | Needs the root data for every item and a model of the JVM's fallback between locales. The owner declined wider locale data for 0.1 |
| Refuse every date and time operation for these locales | Breaks numeric patterns and short names that match today |
| Refuse the items that differ | Chosen. No wrong answer. A single format or parse call that matched keeps matching, unless it needs an item the build lacks |

## Evidence

A probe ran on OpenJDK 25 and on native builds before and after the change. It covered four locales with a script that has no row of its own (`en-Dsrt-US`, `en-Cyrl-US`, `en-Dsrt-GB`, `und-Dsrt`) and Latin controls. It checked every month and weekday in all six text styles, every width of AM/PM, the four non-ISO chronologies the library ships, historical Japanese eras, localized styles, legacy `z` and `zzzz` zones, caller-replaced `DateFormatSymbols`, `Calendar`, `NumberFormat` and `Scanner`.

- Inputs the JVM rejects and this build accepted: 280 before, none after.
- Outputs that differed from the JVM without an exception: 486 before, none after.
- All 1,247 calls that returned a result matching the JVM before still do.
- Two parses changed from `DateTimeParseException` to UOE, because the input needs an item the build lacks.
- A first version sampled one value per item, for example March for short months. It missed British `Sept`, narrow `p`, the Minguo era `R.O.C.`, legacy named-zone parsing, and two regressions: caller-set symbols and the shared name `UTC`. An item now counts as shared only when every value matches.
- `tests/fixtures/ScriptDateData.java`, `ScriptDateDefault.java`, `ScriptDateReview.java` and `ScriptDateRound3.java` match the JVM in every mode. Without the change, `ScriptDateReview` differs on 51 of 112 lines. `ScriptDateDefault` covers a default locale whose script comes from the environment.
- Legacy `MMMM` follows the context rule in the `SimpleDateFormat` documentation. Beside another field it is the format form, which under `und-Dsrt` matches the JVM's (`2024 Mar 11`). Alone, or as `LLLL`, it is the standalone full name, which this build lacks, so it throws. A legacy full-month parse that would consume only the short prefix of a full English name (`Jan` of `January`) throws too, where the JVM reads the whole name.
- Zone names took three more rounds. Lists of names measured from samples kept missing cases. A third round fixed old errors and made 46 new ones, some in locales outside this decision, such as historical offsets for 1900 and `Antarctica/Troll`. The refusal above replaced the lists, following principle 9. Five probes now show no wrong answer in the locales in scope, and outside them no result differs from the build before the change. The largest probe has 26,060 results, and another covers every zone route on 8,650.
- Outside scope, the root locale already parsed zone abbreviations such as `PDT` that the JVM rejects (8 and 24 cases in two probes). That is #384 and is left unchanged here.
- Cost for a program with an ordinary locale: `TimeLocalizedStyles` grows by 69,632 bytes. It runs 1.00% longer (`hyperfine -N -w 3 -r 30`, one pinned core) with 1.21% more instructions, and prints byte-identical output.

## What is given up

A program that formats dates for such a locale gets an exception where the JVM gives its root text.

In such a locale, a zone name throws even where the JVM's name and this build's would agree, such as `UTC` under `z`. The zone ID still gives `UTC` under `VV`. Lists of the names that agree were tried and kept missing cases.

A program that formats text such as a full month name for such a locale and then parses its own output worked before, because both steps used the same wrong data. It now throws. The first probe found 35 such round trips in the four locales above, and 45 when a Unicode extension tag is counted too. `ScriptDateData` keeps them. The text between the two steps differed from the JVM's in every one.

A parse that needs a missing item throws too, also for input the JVM rejects, where both used to throw `DateTimeParseException`. The rejection here came from the wrong pattern and matched the JVM only by chance.

## What would reopen it

Locale data for a script other than a language's usual one, or a real program that needs the JVM's root text for such a locale.

## Amendment, 2026-12-17 (issue 385)

`SimpleDateFormat` ignored the zone names a caller set with `DateFormatSymbols.setZoneStrings`, while `getZoneStrings()` returned them. It now formats and parses with the caller's table, as the JVM does.

The JVM fills an empty or null cell of that table lazily, from the locale's own names. That behaviour was not copied. Any format or parse that reaches such a cell throws `UnsupportedOperationException`, in every locale, before later names are tried, and leaves the cell and the formatter's zone unchanged. `GMT` and numeric forms do not read the table.

- Evidence: three review probes of a model of the lazy fill each found another case it got wrong: invented `GMT` names, a `NullPointerException` that left a null cell behind, and accepted input after an empty cell. With the refusal, a joint probe shows 16 of 16 caller-table lines matching the JVM, every stock-symbol line equal to the build before, and every reached empty cell refused. `CallerZoneStrings` matches the JVM in every mode; `CallerZoneStringGaps` holds the refusals. A program with no date code builds to the same bytes.
- Given up: a caller table with empty cells, which the JVM accepts, throws here when a format or parse reaches one.
- Would reopen it: zone-name data for the locales in question, or a real program that relies on the lazy fill.

