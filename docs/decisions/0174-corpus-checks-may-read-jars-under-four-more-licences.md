# 0174: Corpus checks may read jars under four more licences

- Status: adopted
- Date: 2026-12-22

## Decision

The corpus may fetch jars under BSD-3-Clause, EPL-2.0, MPL-2.0 and the Go licence, to compile an app against them and to check it with `brolgac --check`. The owner agreed on 2026-12-20. Such a jar goes into the download cache only. It is not run, not copied into this repository, and not linked into anything this project distributes.

The list for code that ships stays as it is: `LICENCES` in `scripts/third_party.py`, and `deny.toml`. The four are a separate list, `CORPUS_CHECK_ONLY_LICENCES` in `scripts/corpus_lib.py`, and only jars of the `apps` tier may use it.

## Context

Four apps were pinned in issue 445 without one of their jars, because its licence was not on the list for shipped code. Their findings then counted classes as missing that only the pin had left out.

## Evidence

Issue 514. Each jar is pinned to the version its app names, with the SHA-256 of the file on Maven Central and the licence from its published POM.

| App | Jar | Licence | Findings before | After |
| --- | --- | --- | --- | --- |
| ck | `org.eclipse.jdt:ecj:3.44.0` | EPL-2.0 | 43 | 158 |
| configgen | `net.sf.saxon:Saxon-HE:10.6` | MPL-2.0 | 342 | 332 |
| Jaco | `com.google.re2j:re2j:1.8` | Go licence | 403 | 399 |
| JSON2RDF | `com.google.protobuf:protobuf-java:4.34.1` | BSD-3-Clause | 140 | 137 |

ck gains findings because the check now reads the Eclipse compiler itself. It names classes of the Eclipse platform, Javassist and SLF4J that the pinned jars do not hold, and the manifest lists those as left out.

The selftest of `scripts/corpus_check.py` fails when one of the four passes as a licence for shipped code, or for a jar outside the `apps` tier.

## Licence

None of the four asks anything of someone who only downloads and reads a jar. Their terms concern distribution, and nothing here is distributed.

## What is given up

The check covers jars that record a licence. Most of the older pins record none, and it says nothing about them (issue 566).

## What would reopen it

A corpus jar under one of these licences that is to be run, shipped or linked. That needs the owner and a review of its terms.
