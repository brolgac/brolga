# 0114: Bootstrap arguments the compiler interprets are validated, and a site that fails is refused at build time

- Status: adopted
- Date: 2026-12-12

## Decision

Every `invokedynamic` site the frontend expands itself is checked before any code is emitted for it, and a site that fails the check is a finding (`BootstrapSiteMismatch`) that refuses the build. No expansion takes an owner class, a field, a cast target or a result type from a bootstrap argument that has not been checked against the class holding the site and the call-site descriptor.

- `ObjectMethods.bootstrap`: the record class argument is the class that holds the site; that class is final, extends `java/lang/Record` and has a `Record` attribute; the call-site descriptor is exactly the one for `toString`, `hashCode` or `equals` on that class; the name and getter counts equal the component count; each getter is a `getfield` handle on a non-static field that class declares, with its component's descriptor. The lifter takes the record class from the holding class, never from the argument.
- `StringConcatFactory`: the call site returns a type a `String` can be assigned to.
- `SwitchBootstraps`: the call site is `(selector, int) int`; a primitive selector takes only primitive-class labels, and `int` labels where the selector is `byte`, `short`, `char` or `int`.
- `LambdaMetafactory`: `lambda_check.rs` already held this standard and is unchanged.

A new expansion of a bootstrap method meets the same standard before it is merged.

## Context

The class-file verifier checks a call site's descriptor against the operand stack. It checks nothing in the `BootstrapMethods` arguments; the JVM checks those when the site first links, and throws `BootstrapMethodError`. The compiler expands these sites at build time, so nothing stood in for the JVM's link-time check. Issue 242, found by an outside audit for issue 240: a class file whose `ObjectMethods` class argument was changed from the record to another class made the compiler emit field reads at the other class's offsets on a record receiver. The same audit pointed at `lambda_check.rs` as the model.

## The options weighed

1. **Refuse at build time (adopted).** One check per family, a structured finding, no run-time cost.
2. **Throw `BootstrapMethodError` when the site runs, as the JVM does.** This would keep a program whose bad site never runs. It needs a throwing expansion for every way a site can be wrong and a test that each matches the JVM. `javac` writes none of these sites, so the work would serve only hand-built class files.
3. **Emit a receiver class test before each field read.** This guards the layout and leaves the other disagreements (counts, descriptors, result types) compiled as if they were right.

## Evidence

- The audit's reproducer (`record R(String text)`, class `Other { Object padding; String text; }`, first bootstrap argument patched from `R` to `Other`): JDK 25 throws `BootstrapMethodError`, status 1. `main` before the fix printed `Other[text=null]` with status 0 when built ahead of time, in every optimizer setting, and ended with SIGSEGV under `--run`. With the fix the build is refused and the message names `Other`.
- The implementer found the same kind of hole in two more families and closed them: a concatenation or switch site typed to return something other than what the lifter pushes, and a primitive switch selector with a `String`, class or enum label.
- Twelve tests in `crates/brolgac/tests/check_mode.rs`; the ten that expect a new refusal fail on the frontend before the fix.
- `--check` of the whole standard library (1,290 classes, 12,739 methods) raises no finding. A program with nested, local, empty and generic records, records implementing interfaces, sealed and enum switches, and concatenation of every primitive with the recipe tag characters in constants checks clean.
- An outside review tried to construct a verifier-valid class file that passes the checks and still reads a wrong layout, for the record, concatenation, switch and lambda paths, and found none. It also confirmed that an unchecked bootstrap handle kind or descriptor for concatenation, switch and lambda sites supplies no owner, offset, cast target or result type to the generated code.

## What is given up

- **Sites the JVM links and `javac` never writes are refused.** An `ObjectMethods` site in a class that is not final or has no `Record` attribute; `hashCode` or `equals` with a name list of another length; getters in another order; a primitive switch selector with a `String`, class or enum label. The first could come from a shrinker that strips the `Record` attribute and keeps the generated methods. ProGuard and R8 output has not been tested. A program hit by this keeps the attribute (`-keepattributes Record`), or runs on a JVM.
- **The error comes earlier than on the JVM.** The JVM throws when the site first runs; the build is refused if the method holding the site is reachable.
- **Wrong bootstrap handles for concatenation, switch and lambda sites are not detected.** The JVM fails to link them; the compiler expands them as the real factory. No memory effect.
- Only `javac` output was exercised. ECJ and Kotlin `@JvmRecord` output were not.

## What would reopen it

- A real build tool whose output is refused. The answer then is to widen the check to what that tool writes, with a fixture from its output, never to drop the check.
- A decision to match the JVM's error timing for hand-built class files (option 2).
