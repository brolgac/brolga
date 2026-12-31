# 0276: brolgac has no setting for runtime null checks

- Status: declined
- Date: 2026-12-30
- Issue: #1165

## Decision

brolgac doesn't add null checks to annotated code. `runtime-checks` in the project file stays an unknown key, and a build refuses it.

**Use this instead:** `Objects.requireNonNull` today, and later a `javac` plugin that writes the checks into the class files (#1215). Both do the same on a JVM and in a native binary.

The owner had agreed to the setting on 2026-12-28 as an exception to design principle 11, and took that back on 2026-12-30.

## Evidence

The setting was finished and had passed its tests (#1214). With it, a method in `@NullMarked` code threw a `NullPointerException` when it received null for a parameter that may not be null. A JVM ignores the setting, so the same program runs on there. That hurts in two ways:

- **Tests don't show it.** Many people test on a JVM and ship the native binary. The exception would first appear in production.
- **Code comes to depend on it.** A program that catches the exception to refuse bad input is correct as a native binary only. On a JVM the null gets through.

Java's own assertions are different. `assertions = true` in the project file does what `java -ea` does, so both sides can have them.

A trial shows that a plugin can do the same work. About 50 lines, with JDK 25's own interfaces and no other library, add the checks right after `javac` has written a class file. A small program compiled that way printed the same on OpenJDK and as a native binary.

## Given up

- Until the plugin exists, nobody gets these checks without writing them.
- With the plugin, a project has to add it to its build. It works with `javac` only.

## Not chosen

A report for each parameter that a method doesn't test. People mark their code so that they don't have to write a test for each parameter, and the null check already reports too much (0255).

## What would reopen it

A switch of the JVM that adds the same checks. The setting would then have a counterpart, as assertions do.
