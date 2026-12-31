# Allocation:CaughtException

A method marked `@NoAllocation` can raise an exception such as `NullPointerException` or `ArrayIndexOutOfBoundsException` and catch it. The exception is a new object.

An exception that leaves the marked method does not count. Check the condition with an `if` in place of catching the exception, or move the `try` outside the marked method. A broad `catch` such as `catch (Exception e)` counts every access that could fail below it.

With `runtime-checks = true` under `[null-safety]` in `brolga.toml`, marked code also has runtime null checks of its arguments, though the source shows none. A `@NoAllocation` method that catches the exception of such a check is refused, as for `Objects.requireNonNull`.
