# ScopedValues

This library does not have `ScopedValue`.

For a fresh value held by one thread, use `ThreadLocal` with `set` and `remove` in a `try`/`finally` block. `remove` does not restore an outer binding, so for nested calls pass a parameter or save and restore the prior value, preserving the difference between unset and null. A `ThreadLocal` is mutable and has different inheritance rules.

```java
static void exampleScopedValues() throws Exception {
    ThreadLocal<String> local = new ThreadLocal<>();
    local.set("scope");
    try { System.out.println(local.get()); } finally { local.remove(); }
}
```
