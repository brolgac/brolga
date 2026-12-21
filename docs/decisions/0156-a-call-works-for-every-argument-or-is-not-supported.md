# 0156: A call works for every argument or is not supported

- Status: adopted by the owner on 2026-12-18
- Date: 2026-12-18
- Supersedes: in 0154, the `Class.forName` row, the wording of part 1, the open item on the atomic field updaters, and the first line of "What would reopen it"

## Decision

Principle 15 is added to `AGENTS.md`. A library method that builds behaves as the JDK documents for every argument its signature accepts. A constant argument may only make the call faster or smaller. An API whose argument names a class, a member or a provider is weighed in the form that takes any argument.

Four answers follow.

| Call | Answer | Issue |
| --- | --- | --- |
| `AtomicIntegerFieldUpdater`, `AtomicLongFieldUpdater` and `AtomicReferenceFieldUpdater` | Planned for any class and field name | #449 |
| `Lookup.findVarHandle` and `findStaticVarHandle` | Planned for any class, name and type | #437 |
| `ServiceLoader.load` | Planned for any class. Today a service that is not a class literal is a finding | #460 |
| `Class.forName` of a string constant | Not planned on its own. The form for any name needs its own decision | #104 |

For the updaters and the `VarHandle` lookups:

- Constant arguments resolve to the field at build time, and each access compiles to a direct read, write or compare-and-set of it.
- Any other call finds the field at run time, in a table of the fields it could reach. Those fields lose the facts listed under "Evidence".
- The build reports such a call as a performance finding that names the call and what it costs (principle 6).

In 0154's test, part 1 is a question of degree. It holds when the cost of the any-argument form grows with the whole program, as it does for `Method.invoke`, which keeps every method that could be the target. It fails when the cost is limited to something the program declares, such as the fields of one type, the listed providers or an enum's constants. The rest of 0154 stands, and no other answer in its table changes.

## Context

0154 left the updaters open, because their class and field name are usually constants. Support for constants alone was proposed first. The owner declined that form for two reasons: a user cannot tell from the API that only a literal builds, and accepting it would open the same case for `Method.invoke` and `Field.set` with literal names.

A constant-only form also conflicts with principle 1. Something has to decide what "constant" means. If the optimizer decides, an unoptimized build refuses a program that the optimized build accepts. If the lifter decides by the shape of the bytecode, a name written in place builds and the same name passed through a helper method does not.

The compiler already follows the rule in two places. `Enum.valueOf` takes any name. `ResourceBundle.getBundle` goes straight to a bundle's table for a constant name and takes the ordinary path for any other.

## Options

| Option | Why, or why not |
| --- | --- |
| Every argument, with constants made faster | Chosen. The cost falls only on a program that makes a non-constant call |
| Constants only, with a finding for any other call | Whether a program builds depends on how a name is written |
| Decline the updaters and the `VarHandle` lookups | Principle 12 names `VarHandle` as the newer mechanism, and the any-argument cost was not met in any program or library scanned |

## Evidence

How often the arguments are not constants, counted from bytecode on 2026-12-18. "Libraries" are the 40 of the demand survey, whole jars. "Other jars" are 186 more from the corpus cache. "Applications" are the 69 of the corpus, counting only sites reached from `main`, dependencies included. The first two come from a scan of `javap` output that calls an argument constant when one method pushes it by `ldc`. The third comes from a separate constant analysis over the methods `brolgac --check` reaches.

| Call | Libraries, constant | Other jars, constant | Applications, constant |
| --- | --- | --- | --- |
| `newUpdater`, all three classes | 8 of 8 | 196 of 196 | 5 of 5 |
| `findVarHandle` | 443 of 443 | 11 of 11 | 5 of 5 |
| `findStaticVarHandle` | 0 of 1 | none | none |
| `ServiceLoader.load` | 9 of 24 | 65 of 142 | 26 of 31 |
| `Class.forName` | 118 of 193 | 466 of 1270 | 280 of 459 |

- The one `findStaticVarHandle` site is in caffeine. Its class comes from `Lookup.findClass` with a name built at run time, which raises the same question as `Class.forName` of any name.
- 6 of the 8 libraries that call `ServiceLoader.load` have a call whose class is not a constant. The 5 such sites reached in applications are all wrapper helpers inside dependencies.
- An updater reaches only a `volatile` field of its own type. OpenJDK 25 refuses others with `Must be volatile type` and `Must be integer type`, refuses a field the caller cannot access, and checks the reference updater's `vclass` (probes).
- `findVarHandle` needs the field's exact type: a `String` field asked for as `Object` is `NoSuchFieldException`. It reaches plain and `final` fields too, and a handle of a `final` field refuses writes with `UnsupportedOperationException` (probe).
- What a reachable field loses, read from the optimizer and not measured: the never-null fact (`opt/field_facts.rs`), stability across calls (`opt/load_elim.rs`), and for a static field the singleton fact (`opt/singleton_fields.rs`).
- `ServiceLoader.load` of an unknown class compiles every provider listed on the class path. That cost has not been measured.

## What is given up

- A test for an optional dependency by `Class.forName` of a constant, 280 reached sites in the applications, stays unbuilt until the any-name form is decided. The compiler could have folded it at no run-time cost.
- One non-constant updater or `VarHandle` lookup whose class is also unknown costs every matching field in the program its facts, and puts those fields' names in the binary.

## What would reopen it

- A real program in which the table or the lost facts cost a noticeable share of its speed or size.
- A measurement showing that the listed providers of a real class path make the any-class `ServiceLoader.load` too expensive to compile.
- For member access in general, a form that works for every argument it accepts and keeps no member that the direct form would not keep.
