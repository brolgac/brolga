# 0095: Class path resources are embedded by constant name

- Status: adopted
- Date: 2026-12-11; the rule dates from the resources work and is the counterpart of decision 0069 for bundles

## Decision

The compiler embeds a class path resource in the binary only when reachable code names it with a string constant passed straight to `Class.getResourceAsStream`, `ClassLoader.getResourceAsStream` or `getSystemResourceAsStream`. A name built at run time finds nothing and the build warns at the call. `getResource`, which returns a URL, is not provided while `java.net` is out of scope (decision 0060).

## Context

A built program has no class path at run time. Resources come from the build machine, so the compiler must know at build time which files to copy (principle 4), and copying everything would make binary size follow the class path, not the program (principle 2).

## Evidence

Tests `resources_match_java_cp`, `unreferenced_resources_do_not_grow_the_binary`, `only_lookup_arguments_embed_resources` and `resource_lookups_resolve_by_target_and_receiver` pin the rule, including which receivers and relative names resolve. The status note states each edge.

## Consequences

- A program that computes resource names lists them as constants somewhere reachable, or names them in the project file's resources setting.
- The "Class path resources" row stays `partial` until `getResource` exists; it is "use this instead" for run-time names, not a JVM case.

## What would reopen it

A corpus program that loads resources by computed name and cannot list them. The remedy would be a project setting that embeds by pattern, not a search at run time.
