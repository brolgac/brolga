# 0065: `System.Logger` is written here and forwards to `java.util.logging`

- Status: adopted
- Date: 2026-12-08

## Decision

`System.getLogger(String)` returns a logger that publishes to the `java.util.logging` logger of the same name, which is what the JDK documents for a runtime that has `java.logging`. It is written for this project (`jdk.internal.brolga.PlatformLogger`) and not imported from TeaVM.

A record's source class and method are the first stack frame whose class is not a `System.Logger`, as on the JVM. The compiler marks such classes with a flag in the frame table (`METHOD_LOGGER`), because the runtime has only class names and the rule covers subclasses, subinterfaces and static methods.

## Evidence

- TeaVM's pinned checkout has the interface inside `TSystem`, but its logger is a console stub: one instance for every name, no `java.util.logging`, parameters dropped, a fixed INFO threshold. Editing it would replace all of it.
- Fixtures `SystemLogger` and `SystemLoggerNoCaller` match OpenJDK 25.0.5.1: level mapping both ways, `isLoggable`, `Supplier` and `Object` forms, raw pattern and parameters kept until format time, the caller rule including library frames and the case with no caller left. With the flag never set, 44 output lines differ.
- Programs that do not call it: with the base compiler and runtime on the new library, all 215 fixtures differ from the branch only in two panic line numbers. Against the base library every fixture's bytes differ, because any new library class renumbers class ids (decisions 0027, 0058); 193 keep the same code size, and 21 that reach the enum registry grow about 2.6 KB for the new `Level` enum.
- Demand coverage, 0.1 scope: call sites 98.0% to 98.2%.

## What is given up

- `getLogger(String, ResourceBundle)`: there is no `ResourceBundle` (issue 9).
- `System.LoggerFinder` providers. When the class path's `META-INF/services/java.lang.System$LoggerFinder` names anything and the program reaches `System.getLogger`, the build stops with a `ListedLoggerFinder` finding, because the JVM would log through the provider (or warn about a broken one). The compiler signals this to the lifter with a generated empty marker class, `jdk.internal.brolga.ListedLoggerFinder`; it replaces no library class (compare decision 0061).
- Finding the source walks the stack. Amended 2026-12-13 (issue 181): `LogRecord` now does it at the first read of either name, for `java.util.logging` records as well, so a record nobody reads costs no walk. Amended 2026-12-19 (issue 274): the walk stops at the source frame, has no depth limit and allocates only the two names. 100,000 records through `SimpleFormatter` take 244 ms at depths 0 and 50 and 247 ms at depth 500, against 372, 680 and 4,360 ms before (one pinned core). A program that does not log keeps its file and `.text` sizes.

## What would reopen it

- A surveyed program that logs through a `LoggerFinder` provider.
