# 0174: The licence of a corpus jar is recorded and stops nothing

- Status: adopted
- Date: 2026-12-22

## Decision

A jar that the corpus downloads for its checks may stand under any licence. `tests/corpus/manifest.toml` records the licence as an SPDX expression where the jar's published POM or the licence file inside it settles one, and leaves the field out otherwise. No check reads the field.

This covers jars that go into the download cache, where `javac` compiles an app against them and `brolgac --check` reads them. They are not run, not copied into this repository and not linked into anything this project distributes.

Code that ships keeps its lists: `LICENCES` in `scripts/third_party.py`, `deny.toml`, and the checks on the imported class library.

## Context

Four apps were pinned in issue 445 without one of their jars, because its licence was not on the list for shipped code. Their findings then counted classes as missing that only the pin had left out. The owner first allowed four more licences for such jars, on 2026-12-20. A survey for issue 566 then found that 264 of the 306 jars recorded no licence, so the check had passed most of them unseen. On 2026-12-22 the owner decided that the licence of a jar we neither commit nor ship stops nothing.

## Options

| Option | Why, or why not |
| --- | --- |
| Record the licence, refuse nothing | Chosen. The licences' conditions concern passing copies on, and no copy is passed on |
| A list of allowed licences for checked jars | It guards nothing that reaches a user, and each new licence needs the owner |
| Refuse a jar without a recorded licence | 44 jars name no exact licence, and 20 corpus programs use them |

## Evidence

Issue 514. Each jar is pinned to the version its app names, with the SHA-256 of the file on Maven Central.

| App | Jar | Licence | Findings before | After |
| --- | --- | --- | --- | --- |
| ck | `org.eclipse.jdt:ecj:3.44.0` | EPL-2.0 | 43 | 158 |
| configgen | `net.sf.saxon:Saxon-HE:10.6` | MPL-2.0 | 342 | 332 |
| Jaco | `com.google.re2j:re2j:1.8` | Go licence | 403 | 399 |
| JSON2RDF | `com.google.protobuf:protobuf-java:4.34.1` | BSD-3-Clause | 140 | 137 |

ck gains findings because the check now reads the Eclipse compiler itself. It names classes of the Eclipse platform, Javassist and SLF4J that the pinned jars do not hold, and the manifest lists those as left out.

Issue 566. The POMs of the pinned versions and the licence files in the jars settle 262 of the 306 licences. Of the other 44, 21 POMs name BSD without saying which, 10 name no licence, and 13 name one without its version or one with no exact SPDX expression.

## Licence

This record is a judgement of the project and not legal advice.

## What is given up

Nothing warns when a checked jar stands under an unusual licence. The manifest shows it.

## What would reopen it

A corpus jar that is to be run, shipped, linked or copied into the repository. That needs the owner and a review of its terms.
