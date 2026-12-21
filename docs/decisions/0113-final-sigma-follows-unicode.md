# 0113: Final sigma follows Unicode's rule for every code point; the JVM's difference is recorded

- Status: adopted
- Date: 2026-12-12

## Decision

`String.toLowerCase` turns a capital sigma into the final form `ς` by Unicode's Final_Sigma rule: a cased letter comes before it and none after it, skipping case-ignorable characters on both sides (the UCD's Cased and Case_Ignorable). This holds for every code point, BMP and supplementary. Where the JVM gives the other sigma, the status page lists one difference, with a probe that shows it.

This supersedes decision 0109, which followed the JVM for supplementary code points.

## Context

Issue 204 reported one string where the library and the JVM disagreed, and decision 0109 made the library copy the JVM for supplementary code points, including an effect of position that looked like a JVM defect. The probe written for that work then showed about 26,000 BMP code points on which the JVM also departs from Unicode (issue 231). JDK-8133167, open since 2015, gives the cause: the JDK still applies Unicode 4.0's Final_Cased condition (a cased letter before the sigma and none after, within the closest word boundaries), which Unicode 5.0 replaced with Final_Sigma.

## The options weighed

1. **Unicode everywhere (chosen).** One rule, the published one, statable in a sentence. Output differs from the JVM for a sigma beside the characters where the two rules disagree.
2. **The JVM everywhere (rejected).** It matches the JVM exactly. The BMP half has no compact rule, so it needs a table of about 26,000 classifications read off JVM output: JVM-derived data in the tree, of the kind removed for the random samplers (decision 0097). It also copies a known, long-open JDK bug.
3. **The JVM for supplementary code points, Unicode for the BMP (rejected; decision 0109).** It matches the JVM where matching is cheap, but follows neither rule. Nobody could predict the output without reading the runtime, and the status page would have to explain a difference that holds for some characters only.

The owner chose option 1 on 2026-12-12, in two rulings recorded on issue 231.

## Evidence

- `tests/probes/FinalSigmaContext.java` on JDK 25.0.5.1 lower-cases four strings for every code point and reads which sigma results: backward, a code point is cased if `c + "Σ"` ends final, skipped if only `"A" + c + "Σ"` does, else other; forward, cased if `"AΣ" + c` does not end final, skipped if `"AΣ" + c + "a"` does not, else other. 4,456,448 strings.
- Against the UCD (Unicode 16.0.0 `DerivedCoreProperties.txt`), backward class, BMP without surrogates and the two sigmas:

| UCD class → JVM class | Count | Examples |
| --- | --- | --- |
| other → skipped | 25,745 | `"`, `-`, digits, `_`, `²`, Mc marks, U+3400..4DBF, bopomofo |
| skipped → other | 140 | `:`, `^`, `` ` ``, `¨`, all Sk |
| skipped → cased | 71 | U+02B0..02B8 and other Lm that are also Cased |
| cased → skipped | 2 | U+00AA, U+00BA |
| cased → other | 52 | U+24B6..24E9 |

  Forward gives the same counts except 72 for skipped → cased; the extra one is U+0345, the only BMP code point whose two JVM classes differ. BMP classes were read at index 0 and 1 only.
- Supplementary code points, on the JVM: none is skipped; before the sigma a letter (Lu, Ll, Lt) counts as cased only at index 0 of the string; after it, a letter is cased at any index. Checked on all of them in eight contexts, 8,388,608 strings, no mismatch.
- Single strings, JVM against library: `"A0Σ"` ς, σ; `"AΣ:B"` ς, σ (the JDK bug's own example); `"A:Σ"` σ, ς; `"A𐨏Σ"` σ, ς; `"A一Σ"` σ on both.
- The run probe `tests/status/FinalSigma.java` prints 25 strings and ten contexts over every assigned supplementary code point; 16 strings and 8 contexts differ from the JVM. The status check fails if they stop differing.
- A runtime unit test holds seven supplementary cases to Unicode's answers, taken from the rule and the UCD, not from JVM output. `LocaleCaseMapping` keeps `Σ` in its exhaustive alphabet and leaves out the strings where U+10A0F comes just before it; with that filter off, only the length-3 hashes differ from the JVM.
- Nobody read the JDK's source. That one cause explains the supplementary behaviour too is likely, not shown.
- The probes and the fix are the work of an outside contributor (pull requests 230 and 235).

## What is given up

For a sigma beside those characters, `toLowerCase` prints a different sigma than the JVM. The strings are rare: a sigma next to a digit, quote, hyphen or similar inside a word, or next to a supplementary character. A program that needs the same bytes on both chooses the form itself after lower-casing.

## What would reopen it

- A real program that depends on the JVM's answer.
- A JDK release that fixes JDK-8133167: the run probe stops differing and `just status` fails on the row.

## Amendment, 2026-12-13: the JDK fixes this in release 28

JDK-8133167 ("String.toLowerCase() for sigma does not use Final_Sigma condition") is resolved as fixed with fix version 28, read from the JDK's bug tracker on this date. So the difference from the JVM ends when the target moves to Java 28, and the reopening condition above is expected to fire then: the run probe stops differing and the status row is removed.
