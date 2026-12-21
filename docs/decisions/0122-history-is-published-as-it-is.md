# 0122: The repository is published with its history as it is

- Status: superseded by 0165
- Date: 2026-12-13
- Issue: #23

## Decision

When the repository becomes public, it is this repository with every commit it has. History is not rewritten and no fresh repository is started. The current tree is cleaned of the maintainer's machine names and of private addresses, and a selftest keeps it clean.

## Context

Before the first public release the whole history, every tag and every commit message were scanned for what should not be published: secrets, personal data, machine names and addresses, names of private services, cloud identifiers, and third-party text.

## Evidence

The scan read every commit reachable from `main` and the tags, including files later deleted, on 2026-12-13. Its report is not committed; these are its results, with the owner's ruling on each.

| Found | Where | Ruling |
| --- | --- | --- |
| No secret, token, key or credentials file | anywhere | Nothing to rotate |
| The owner's full name and personal email address | about 500 commits | Accepted. The name is fine, and the address already belongs to the owner's public account |
| The name of a private service of the owner's, its package and class names, and how its request handling behaves, in the tests and benchmarks built from it. None of its source, and not its public domain or hosts | tree, history, commit messages | Accepted. Nothing in it is confidential, and the service does not rely on these being unknown |
| One address on a private network and one machine name on 16 lines | tree | Removed from the tree; they stay in history, where they are harmless |
| Commits on pull-request refs that never merged | the host's refs | Accepted |

The scan compared every line of 35 characters or more in the private service's history with every blob here, and found no shared source.

## Why not a rewrite

- Every commit hash would change. All signatures would be lost; the contributor's could not be made again by us.
- Decision records, closed issues, release notes and `PROGRESS.md` cite commits by hash.
- A rewrite in place does not remove the old commits from the host, which keeps them reachable through pull-request refs. Removing anything for certain needs a new repository.
- Nothing found needs removing.

## What is given up

The association between the owner's name and the private service's name, which did not exist publicly before, exists once the repository is public. The owner accepted this on 2026-12-13.

## What would reopen it

A secret found in history. That is handled by rotating the secret first, and then by a new repository if the content itself must go.

## Amendment (2026-12-14, issue 272)

The owner decided on 2026-12-13 that the tree stops depending on the private web gateway and stops naming it, while history keeps what it has. Since this amendment the tree holds and builds none of its sources (the project is about 430 Java files; the tests compiled 18 of its classes). Its role went to snakeyaml-engine, a public corpus program (decision 0128). Its tests went to that program's corpus run, which now also runs unoptimized, as a JIT run and with a collection on every allocation, and to two fixtures written here, `ManualClockWindows` and `InterfaceParameterNullCheck`. Records keep their numbers and say "the private gateway". `main_verify.py selftest` fails on the project's name or its package anywhere in the tree, records included.
