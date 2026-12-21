# 0061: The library reaches class path `java.time` providers through one generated hook class

- Status: adopted; superseded in part by [0161](0161-one-hook-class-serves-every-service-the-library-loads.md) (the hook class serves other services too, and is renamed)
- Date: 2026-12-07

## Decision

`java.time` finds a `Chronology` or `ZoneRulesProvider` that the class path lists in `META-INF/services`, as `java -cp` does. The library calls a hook class, `jdk.internal.brolga.TimeProviders`, whose library copy does nothing. When the class path lists either service, the compiler generates a class of the same name that passes each service's provider table to `ListedTimeProviders`, and puts it in the library class's place. The compiler reads these two service files for every class path compile, since a program needs no `ServiceLoader` call of its own to use them.

`TimeProviders` is the only library class the compiler replaces. A second one needs its own decision.

## Evidence

Measured on the build host against main `e665843`, class path builds:

- Fixture `time-providers` (good, broken and absent service files) matches the JVM; behaviour was settled by JVM probes: when providers load, what a failing or missing provider throws on first and later use, the lookup order in `Chronology.of`, and what `getAvailableChronologies` holds.
- Hello and `TimeZones` are byte-identical to a control build of main plus the two new library classes. `TimeDates`, which calls `Chronology.of`, differs only in register choices.
- Instructions to compile Hello: 2,427.37M to 2,427.97M on main, 2,427.69M to 2,427.95M with the change, five pinned runs each. Compile budget: Hello +0.1%, gateway +0.2%, exp4j +0.0%, nbody-1 +0.0%.
- A first design returned a `ServiceLoader` from the hook and looped in `ZoneRulesProvider`. Reachability runs before optimization, so that kept `ServiceLoader` code in every zone-using program and the executables grew. The loops moved to a second library class for that reason.
- Edits to `ZoneRulesProvider.java` and `Chronology.java` keep the line number of every later line, because line numbers are compiled into the frame table and moving them changes the bytes of each program that uses the class.

## What is given up

- A special case in the compiler for one library class name.
- A zone provider that registers a clashing ID: the JVM asks the provider for its IDs a second time and removes those; `getAvailableZoneIds` there is a snapshot. Here the registration is all or nothing and the view is live. Visible only through a provider's side effects or after a failed registration.
- A user-defined chronology cannot parse dates: `AbstractChronology.resolveDate` is missing (decision 0059), and such a parse is a build finding.

## What would reopen it

- A second library service that must load without a `ServiceLoader` call in the program: generalize the hook then, not before.
- A program that depends on the clashing-ID detail.
