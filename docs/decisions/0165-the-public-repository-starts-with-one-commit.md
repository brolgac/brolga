# 0165: The public repository starts with one commit

- Status: adopted; supersedes 0122
- Date: 2026-12-19
- Issues: #464, #270

## Decision

At 0.1 a new repository becomes the public `brolgac/brolga`. Its first commit is the tree of `main` after the rewrites of #464. Today's repository takes another name and stays private as the archive.

- **Issues** that are not internal move to the new repository while it is still private, and keep their numbers (amended below).
- **Contributors** are credited in a file, because their commits stay in the archive.
- **Releases** 0.0.1 to 0.0.6 stay in the archive. 0.1 is the first public release.

What 0122 asks of the tree stays: no machine names and no private addresses, kept by a selftest.

## Why

- A comparison of our library with OpenJDK's source (#464) marked 26 short pieces that a model may have written from memory. They are written again before 0.1, but the history and the six releases hold the old text.
- A rewrite of the history in place does not remove it. The host keeps the old commits reachable through pull-request refs, of which there are 31, and their owner cannot delete them. Decision 0122 found the same.
- A filter removes only what is found. The comparison misses short pieces, and nobody has run it on older versions of the files.
- Both ways change every commit hash and lose every signature, so a filter keeps little that a new start gives up.

## What is given up

- The public sees no history: about 1,480 commits, and with them the reasons in their subjects and `git blame`.
- Commit hashes in decision records, `PROGRESS.md` and issues lead nowhere outside the archive.
- Signatures show nothing about the code from before the first commit.

## What would reopen it

A written opinion that the old text may be published, before the new repository is public. Afterwards nothing does: what is public stays public.

## Amended 2026-12-21: issues keep their numbers

The new repository's issues keep the numbers they have today. Before it is public, the bot creates them in order of the old numbers: a copy where an issue moves, and a closed placeholder that points to the archive where the old number was an internal issue or a pull request. GitHub numbers issues and pull requests from one sequence, so each new number equals the old one. No reference in the tree changes.

**Evidence.** A script that rewrote references from a mapping (branch `issue-renumber`) was reviewed on 2026-12-21 and found unsound, and three findings were checked against the code. It missed plain citations such as "issues 387, 390, 392 and 393" and the issue lists in `tests/status/features.toml`, from which the status page and compiler messages take their numbers. It rewrote a link's target but not its label, giving `[#483](…/issues/1483)` in 84 places. It rewrote another project's issue number, regalloc2's #271. The tree holds about 700 references, and the script told ours from others by the text around them.

**What is given up.** The public tracker has gaps filled by closed placeholders, about one for every internal issue and pull request. A moved issue's comments are posted by the bot, as with any copy. Creating about 520 issues takes time under GitHub's rate limits; the release-day script spreads them out and resumes after an interruption.

**What would reopen it.** A way to move issues that keeps their numbers.
