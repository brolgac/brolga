# 0186: A mode is a named set of settings, and a project's own settings win

- Status: adopted
- Date: 2026-12-23
- Issues: #378, #396

## Decision

A program that needs something else than the default says what kind of program it is, with one setting in `brolga.toml`. This **mode** names the need, such as a game's need for short pauses, and stands for a set of settings that we choose and can change in any release.

1. **The project's own settings win.** Each part of a mode is a setting of its own. One that the project gives itself beats the mode's value, because it is more specific.
2. **A setting that no longer makes sense gets a warning.** When a later release drops a setting, or changes a mode so that the project's own value has no effect or works against it, the build says so, names the setting and says what the mode does now. The program still builds.
3. **Few settings.** A tuning setting exists only as a part of a mode. An idea that no mode uses gets no setting.
4. **A mode earns its place.** It has a measured gain over the default on a benchmark shaped like its kind of program. "Game" is the only one planned. A mode for services would follow if starting more classes ahead of time (#48) shows such a gain.
5. **Neither a mode nor its settings change what a program prints.** They may change time, memory and size. Every mode passes the same differential tests as the default.

`brolgac --settings` shows for each value whether the mode or the project gave it.

Each mode gets one short page: what it does, what it costs with measured numbers, and how to write code that suits it. Its settings are listed at the end, for the few who need them.

A program that calls the collector hint of #396 gets marking in steps without choosing a mode, because the call already says what the program needs. The call does nothing on a JVM.

The names of the setting, its values, the parts and the call are the owner's and still open.

## Context

The design of #378 brings the longest pause under a frame by marking in many short steps. That needs a check at every store of a reference, which costs up to 5.9% more instructions, so it can't be in every build.

The owner's objection to a setting for short pauses alone, 2026-12-23: a JVM is hard to tune because it has so many flags, and brolgac should not go the same way. The owner proposed a page for each use case and a bundle of settings whose contents can change later, in which a project's own values win.

Decision 0017 keeps settings that change no behaviour out of the project file, because they vary from one build to the next. A mode and its settings don't vary. They describe the program, so they belong in the file, and this record adds that one exception to 0017. An unknown key in the file stays an error, while a setting that an earlier release had gets the warning of rule 2.

## Evidence

Reasoning and the owner's experience with JVM flags, not measurement. The costs of the store check are measured on 14 programs in `tests/benchmarks` and a frame loop: 0 to 5.9% more instructions and 2.6% to 4.9% more code.

`brolga.toml` has six settings today. `max-heap` and `stack-size` are the only two that a developer would tune, and both change behaviour, so they stay outside the modes.

## What is given up

- A new release can change how a program in a mode performs without any edit to the project.
- A setting, once released, has to be known for good, so that a later release can warn about it.

## What would reopen it

- A useful setting that fits no mode. The owner thinks one is fairly likely to turn up, and rule 3 then changes.
- Settings that pile up although each belongs to a mode.
- Two modes that a single program needs at once.
