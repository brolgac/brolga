# 0150: The kind of a change says what evidence it needs and who agrees to it

- Status: adopted
- Date: 2026-12-16

## Decision

`CONTRIBUTING.md` sorts changes into five kinds: matching the JVM, differing from it on purpose, compiler and runtime internals, new public surface, and maintenance. Each kind has its evidence and a person or agent who agrees to it. A change of two kinds meets the requirements of both. The owner decides new public surface before any code, and agents decide the other four.

The owner also keeps six things: what the project is for, what cannot be taken back, who is trusted, any weakening of a check, any change to `AGENTS.md` or `CONTRIBUTING.md`, and adding a dependency.

New public surface is decided case by case. A utility that does not belong in this repository may get one of its own; no such repository exists yet.

Contributors read their own diff, open the description with a short summary, and say how a defect was met.

Three rules are declined:

- **A person reads every change before review.** Endorsed machine accounts stay allowed, and their owners answer for what they send.
- **People write the descriptions.** A model may write one.
- **The owner agrees to every deliberate difference from the JVM.** Each one is on the status page, and the owner samples them.

## Context

Issue 368 asked what to take from the Go team's "Go Contributions in the LLM Era" (https://go.dev/blog/llm-era, 2026-12-14). The post answers a flood of generated changes with rules for contributors and a human review of each change. This project is more experimental than Go and is built largely by agents, so the owner asked instead when a person's judgment is needed and how agents can safely have the rest.

An agent can be trusted as far as something independent of it can show that it is wrong. The JVM does that for matching behaviour. Nothing does it for whether a feature should exist. An agent that can loosen its own check is not held by it, so weakening a check is the owner's.

## Evidence

- All 28 pull requests from the one outside machine account were merged, so the flood the post describes has not happened here. The repository is private.
- Their descriptions have a median of 1,783 words, between 492 and 4,906 (`gh pr list --json body`, split on white space, 2026-12-16).
- Work changes kind partway. Final sigma first matched the JVM (pull request 230) and then followed Unicode with a recorded difference (pull request 235). Decision 0137 removed a model of the JVM's buffers fitted to 85 probed documents.
- Tests settle internals less well. All 280 runtime tests passed on a change that could split a datagram (decision 0148).

The sorting rests on reasoning, and a second model criticised the draft before it was adopted. Its effect has not been measured.

## What is given up

Without a person reading each change, a mistake that the author's model and the reviewer's model both miss reaches `main` unless a test catches it. Work on new public surface, loosened checks and the rule files waits for one person.

## What would reopen it

- A defect reaches a release that a person reading the change would plausibly have caught.
- A program breaks on a deliberate difference that the owner would have refused.
- The repository is public, and reviews of pull requests that are not merged take a notable share of review work.
- Waiting for the owner regularly holds up work that turns out to need no judgment.
