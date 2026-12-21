# 0009: Unseeded FxHash for the compiler's maps

- Status: adopted
- Date: 2026-12-05

## Decision

Every `HashMap` and `HashSet` in `brolgac` and `brolga-frontend` is `rustc_hash`'s. It is unseeded, so a map iterates in the same order in every process.

## Context

The standard library's default hasher is SipHash with a random seed per process. It is slower, and it made any accidental dependence on iteration order show up as a difference between runs.

## Evidence

- Compile instructions fell 12 to 15% on the four budget programs (hello 3.5 G to 3.13 G, gateway 11.29 G to 9.58 G, exp4j 6.19 G to 5.41 G, nbody 8.98 G to 7.83 G).
- All 136 release objects and 164 corpus binaries were byte-identical before and after.
- The 40 places that iterate such a map were each shown order-free or changed to a container with a defined order.

## Consequences

- The random seed no longer exposes an order dependence by accident. So the rule is explicit: code that iterates a map sorts, collects into an ordered container, or states why order cannot reach output.
- FxHash is not resistant to chosen collisions. The compiler's input is the developer's own program, so that is accepted.

## What would reopen it

The compiler accepting untrusted input as a service, where chosen collisions would matter.
