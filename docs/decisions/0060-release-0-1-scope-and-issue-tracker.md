# 0060: What the 0.1 release covers, and open work lives in the issue tracker

- Status: adopted; superseded in part by 0136 (threads and `java.util.concurrent`) and 0153 (the library bar)
- Date: 2026-12-07

## Decision

**Scope of 0.1.** Agreed with the owner. 0.1 targets Java 25 behaviour, except for named large features. The wording never claims Java compatibility, which is a certified term.

| Question | Answer |
| --- | --- |
| Platform | Linux x86-64 only. Linux aarch64 passes verification but is not a 0.1 release target |
| Distribution | GitHub, private until release; releases are CI artifacts |
| Library bar | Every `java.*` member called by the public corpus, the `jtreg` selection, and a survey of popular open-source libraries. Public sources only, so anyone can rerun the claim. Progress is measured by `just demand-coverage` |
| Out of scope, each named on the status page with its reason | Threads and real `java.util.concurrent`; reflection and `java.lang.invoke`; networking (`java.net`, `java.nio.channels`); the foreign function and memory API (`java.lang.foreign`); macOS and Windows; locales beyond English and charsets beyond the six shipped |
| Fuzz bar | 250,000 generated programs with no unexplained difference from the JVM, accumulated over counted runs |
| Independent evidence | OpenJDK's `jtreg` selection run, with each failure fixed, pinned or marked out of scope |
| The private gateway | Not part of any stated bar. Its class names and structure, as seen through the test drivers and notes, may be published |

**Where open work is tracked.** Open work is a set of issues in the project's issue tracker, grouped into milestones: the 0.1 library bar, 0.1 evidence, 0.1 status page, 0.1 release, and after 0.1. `PROGRESS.md` no longer lists unfinished work or carries a row per merge. It keeps what an issue is the wrong place for: the ABI and runtime invariants, toolchain constraints, benchmark history, direction, the design detail of the pre-1.0 developer features, and what is not planned. Decision records stay in this folder.

## Why

- The same list in a text file and in a tracker has to be edited twice per merge, and the two drift.
- An issue can carry a size, a state and a link to the merge that closed it. A table row cannot be filtered or assigned.
- The scope itself is a decision, so it belongs in a committed record, not only in issue text.

## What is given up

- A reader of the repository alone, without the tracker, no longer sees what is unfinished. Until the repository is public the tracker is private too.
- `PROGRESS.md` dropped its dated snapshots: the gateway surveys, the corpus baselines before the last library slice, and the pre-release ordering table. They remain in the file's git history before this change.

## What would reopen it

- Moving off the tracker's host, or a tracker that cannot be exported: the open list would come back into the repository.
- A change to any scope row is a new decision that supersedes this one.
