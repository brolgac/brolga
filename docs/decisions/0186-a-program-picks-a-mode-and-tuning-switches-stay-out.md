# 0186: A program picks a mode for what it is, and tuning switches stay out

- Status: adopted
- Date: 2026-12-23
- Issues: #378, #396

## Decision

A program that needs something else than the default says what kind of program it is, with one setting in `brolga.toml`. The setting names the need, such as a game's need for short pauses. What a mode does is ours to decide and to change in any release.

1. **No switch for a single part.** What a mode turns on has no option of its own. One is added only when a real program needs it and no mode can cover it.
2. **A mode earns its place.** It has a measured gain over the default on a benchmark shaped like its kind of program. "Game" is the only one planned. A mode for services would follow if starting more classes ahead of time (#48) shows such a gain.
3. **A mode never changes what a program prints.** It may change time, memory and size. Every mode passes the same differential tests as the default.

Each mode gets one short page: what it does, what it costs with measured numbers, and how to write code that suits it.

A program that calls the collector hint of #396 gets marking in steps without choosing a mode, because the call already says what the program needs. The call does nothing on a JVM.

The names of the setting, its values and the call are the owner's and still open.

## Context

The design of #378 brings the longest pause under a frame by marking in many short steps. That needs a check at every store of a reference, which costs up to 5.9% more instructions, so it can't be in every build. The first proposal was a setting for short pauses.

The owner's objection, 2026-12-23: a JVM is hard to tune because it has so many flags, and brolgac should not go the same way. The owner proposed a page for each use case and a bundle of settings whose contents can change later.

Decision 0017 keeps settings that change no behaviour out of the project file, because they vary from one build to the next. A mode doesn't vary. It describes the program, so it belongs in the file, and this record adds that one exception to 0017.

## Evidence

Reasoning and the owner's experience with JVM flags, not measurement. The costs of the store check are measured on 14 programs in `tests/benchmarks` and a frame loop: 0 to 5.9% more instructions and 2.6% to 4.9% more code.

`brolga.toml` has six settings today. `max-heap` and `stack-size` are the only two that a developer would tune, and both stay, because they change behaviour.

## What is given up

- A developer who wants one part of a mode and not the rest has no way to say so.
- A new release can change how a program in a mode performs without any edit to the project.

## What would reopen it

- A real program that needs one part of a mode and is hurt by another.
- Two modes that a single program needs at once.
