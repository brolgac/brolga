# 0089: The default locale follows the machine, and a call that needs missing locale data throws

- Status: adopted (issue 151). The first version of this record, written the same day, kept US English on every machine; the owner reversed it.
- Date: 2026-12-11

## Decision

A built program reads its default locales from the environment as the JVM does. A call that needs locale data the library lacks throws `UnsupportedOperationException`. When the locale came from the environment, the message names the locale, the variable that chose it, and two ways out: run with `LC_ALL=C.UTF-8`, or call `Locale.setDefault(Locale.US)`. A program that never formats for the default locale behaves the same on every machine, and nothing throws at startup.

The owner's reason: a loud failure is preferred to output that differs from the JVM's with no error.

## Evidence

Probes on OpenJDK 25.0.5.1, glibc, Linux, listed in the implementer's report for issue 151 and pinned by differential tests in 39 environments:

- `LC_ALL` wins. Otherwise `LC_MESSAGES` then `LANG` choose the default and display locale and `user.*`; `LC_CTYPE` then `LANG` choose the format locale, and each part it lacks comes from the display locale.
- Unset, `C` and `POSIX` give `en_US`. `C.UTF-8` gives `en`.
- When any category names a locale the machine has not installed, every default is `en_US`, including for categories Java never reads.
- `@latin`, `@cyrillic`, `@devanagari` and `@iqtelif` give a script, so `Locale` carries one. `@nynorsk` gives variant `NY`.
- The runtime learns whether the locales are installed with `setlocale(LC_ALL, "")` and puts the earlier locale back. `newlocale` leaks a name under glibc and failed LeakSanitizer.

Cost, measured on the reference machine: hello is 1,029,320 bytes before and after; compiler instructions +0.02% on hello and exp4j and +3.3% on nbody-1, which reaches `NumberFormat`.

## What is given up

- On a machine whose locale is not English, formatting numbers, dates and names for the default locale throws until the program or its environment chooses a supported locale. Data exists for the root locale, `en` and `en_US`.
- Calls that returned English for any locale now throw outside that set: `Currency.getSymbol(Locale)` and `getDisplayName(Locale)`, `Locale.getDisplayName(Locale)`, localized zone offsets, and `Scanner` on a number written with separators.
- `new SimpleDateFormat("yyyy-MM-dd")` throws under such a locale although its output would not depend on it, because it loads symbols when it is made.
- Amended 2026-12-11 (issue 186, from a second review with JVM probes): three more calls throw under a default locale without data, where they used to differ silently. Logging a record with parameters throws from `Formatter.formatMessage`, where it printed the raw pattern. `Currency.getInstance("XXX").getSymbol()` throws, where it printed the English symbol. `new SimpleDateFormat(pattern, DateFormatSymbols)` throws even for a pattern without digits.
- Amended 2026-12-20 (#311): `Currency.getSymbol(Locale)` and `getDisplayName(Locale)` no longer throw for a locale without data, also as the default locale. They return the ISO 4217 code, the fallback their documentation gives for a symbol or name that cannot be determined. This replaces what the list above and the amendment for issue 186 say about these two methods. Given up: a program gets `USD` where the JVM prints `US$` in `en-GB`, with no error, and the status page lists that as an allowed difference. Formatting an amount for such a locale still throws. Evidence: a probe over 20 locales, before and after and on OpenJDK 25, in which only these two methods changed, and the fixtures `CurrencyNoData`, `CurrencyNoDataDifferences` and `CurrencyFormatNoData`.
- Amended 2026-12-23 (#571): on macOS the default locale is the first preferred language of the system settings, as on the JVM, with the region of the formats when the language names none. The environment counts only when no language is set, or in a privileged process (decision 0101). CoreFoundation answers. It is loaded when the default locale is first needed, which takes about 3.3 ms on an M5 Ultra, and a program that never asks loads nothing. A program that is refused the thread for the question ends with a message and status 1, because another locale without a word would be wrong output. Of 2,298 cases compared with the JVM on macOS 27.2, 2,239 are equal. The rest are formats without a region, Sundanese, and `en_US_POSIX`. The message about missing data still advises `LC_ALL`, which doesn't help there; `INSTALL.md` names the options that do.
- Amended 2026-12-20 (#509): a `cu` or `rg` key in a locale never gives another currency's symbol or another region's number format. What the library knows is answered, and the rest throws, naming the locale and the key. Given up: under a region whose numbers look different, such as `rg-dezzzz`, even a plain `2` throws. Evidence: 10,972 rows of probes compared with OpenJDK 25 with no wrong value, and the fixtures `CurrencyKeys`, `CurrencyKeysNoOp`, `CurrencySetterState`, `CurrencyKeyFallback` and `CurrencyRegionNumbers`, which covers all 258 regions.
- A `Scanner` under such a locale reads a localized `NaN` or infinity token as not a number, where the JVM may read a number. This is the one known silent difference left in the scanner.
- The message names `LC_ALL=C.UTF-8`, not `LC_ALL=C`, because `C` also makes the standard streams ASCII.

## Known differences that stay

- `Level.getLocalizedName` returns the English name under every locale. Throwing there would drop log records that need no locale data.
- Names from `locale.alias`, such as `LANG=french`, are not translated.
- Lithuanian upper-casing keeps a U+0307 that follows `i` and then U+1D62 or U+2071, where the JVM drops it. No rule could be derived from the JVM's answers, and the Unicode rules do not describe it. The probe is `tests/status/LocaleCase.java`. Reopen when a program needs it and a rule is found.

## What would reopen it

More locale data (CLDR for further languages) shrinks the set that throws; it does not change the rule. A measured need for English output on every machine is met by the two ways out, not by a default.

**Amended 2026-12-11 (issue 160).** The no-argument and `Locale` forms of `toUpperCase` and `toLowerCase` now follow Turkish, Azeri and Lithuanian as the JVM does (`LocaleCaseMapping`, compared in six locale environments), so that line left the list above and the Lithuanian line replaced it. Measured cost: compile instructions -0.9% on hello, hello 4,056 bytes larger, the no-argument forms 0.9 ns slower a call on a loop that only maps case, the `Locale` forms 12.8% faster.
