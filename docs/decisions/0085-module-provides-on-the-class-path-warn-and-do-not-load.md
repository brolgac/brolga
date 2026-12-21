# 0085: A module's `provides` on the class path gets a warning and is not loaded

- Status: adopted (the warning); declined for now (feeding `provides` into `ServiceLoader`)
- Date: 2026-12-10

## Decision

The compiler has a class path and no module path. A `module-info.class` on it is read for one purpose: each `provides S with P` for a service the program can load, whose provider no `META-INF/services` file lists, produces a build warning and a `--check` finding (`UnreadModuleProvides`, category `Ignored`). The build goes on and the program behaves as `java -cp` does: `ServiceLoader` does not find the provider (issue 131).

The warning's advice depends on the provider. Where a service file would work, it says to list the provider. Where the class path cannot instantiate the provider at all, as with a class whose only way in is `public static provider()`, it says so. For `System.LoggerFinder`, whose providers are not supported listed or not, it says that.

`provides` does not feed `ServiceLoader`. Doing so would make a built program differ from `java -cp` on the same class path, so it would be a project setting under principle 1, not a default.

## Evidence

- Probe on JDK 25 with a jar whose descriptor has `uses` and `provides` and no service file: `java -p app.jar -m app/app.Main` finds the providers; `java -cp` finds none. The built program matched `java -cp` before and after this change.
- One differential test with eight cases, each also comparing the binary's output with `java -cp`: a jar and a folder with two unlisted providers (both warn), one listed (the other warns), both listed (none), a module with no `provides` (none), a service nothing loads (none), a `provider()`-only class (its own wording), a `LoggerFinder` (its own wording).
- Noise: none of the corpus programs warns, with or without the limit to loadable services. Of 34 library jars that carry a descriptor, all 26 `provides` pairs are also listed in `META-INF/services`, so none warns.
- `Hello` builds to the same bytes with the base compiler and with this one.

## What is given up

- A program written for the module path that relies on `provides` alone loses its providers here, with a warning in place of the behaviour.
- Class files named as bare arguments are not on the class path, so their descriptors are not read and get no warning.
- A descriptor that does not parse is skipped without a message, as `java -cp` skips it.

## What would reopen it

A real program that needs module-path service lookup. The answer would be a project setting that says the program runs on the module path, applied to every build of the project.
