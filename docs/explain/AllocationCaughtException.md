# Allocation:CaughtException

A method marked `@NoAllocation` can raise an exception such as `NullPointerException` or `ArrayIndexOutOfBoundsException` and catch it. The exception is a new object.

An exception that leaves the marked method does not count. Check the condition with an `if` in place of catching the exception, or move the `try` outside the marked method. A broad `catch` such as `catch (Exception e)` counts every access that could fail below it.
