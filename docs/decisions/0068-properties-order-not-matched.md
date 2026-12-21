# 0068: `Properties` iteration order is not matched to the JVM's

- Status: declined
- Date: 2026-12-08

## Decision

`java.util.Properties` keeps the order of the `Hashtable` it extends. Its order in `list`, `store`, `toString`, `keySet` and `stringPropertyNames` is not made to match the JVM's. Issue 62 is closed as not planned.

This follows the owner's rule recorded in decision 0064: where the documentation leaves an order open, an unordered collection is not bound to the JVM's order. `HashMap` and `HashSet` stay matched under decision 0005, because that match exists, is tested, and covers the collections programs print most.

## Evidence

- The JDK 25 API documentation for `Properties` and `Hashtable` states no iteration order for any of the methods above.
- A probe on OpenJDK 25.0.5.1, made while fixing issue 61, showed the JVM's `Properties` order differs from its own `Hashtable` order for the same keys. Matching it would mean deriving a second hash-table order from probes.
- The order here depends only on the sequence of operations, so one program gives the same output on every run and every build.

## What is given up

- A program that prints a `Properties`, or writes one with `store` or `list`, produces its entries in a different order than on the JVM. The file loads to the same contents; a byte comparison of the two files differs.
- Fixtures that print a `Properties` sort the keys first.

## What would reopen it

- A surveyed library or a reported program whose behaviour, and not only the order of its output lines, depends on the JVM's `Properties` order.
