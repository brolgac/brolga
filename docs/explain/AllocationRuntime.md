# Allocation:Runtime

A method marked `@NoAllocation` makes a call that the runtime answers by making an object, such as `Arrays.copyOf`, a string method that returns a new string, or `getClass()`.

Keep the result of the call and reuse it, or do the work without a copy. A `Class` object, as from `getClass()`, `Foo.class` or a `static synchronized` method, is made at its first use and counts.
