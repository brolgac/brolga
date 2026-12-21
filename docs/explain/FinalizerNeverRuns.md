# FinalizerNeverRuns

A class the program can create declares or inherits a nonempty finalizer. Its finalizer will never run in the compiled program.

Move cleanup to an explicit `close()` operation. Use `try`-with-resources for an owned resource.

Finalization is not supported. `Cleaner` is the JDK replacement when cleanup after reachability is needed, though this library does not provide it yet.

For example, `new Child()` produces this warning when `Child` inherits an overridden, nonempty `finalize()` from `Parent`.
