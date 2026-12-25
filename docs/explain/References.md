# References

This library has `WeakReference`, `PhantomReference`, `ReferenceQueue` and `WeakHashMap`. It does not have `SoftReference` or `Cleaner`.

| Used for | Use instead |
| --- | --- |
| a cache | a `LinkedHashMap` with a size limit in `removeEldestEntry` |
| cleanup when an object is no longer used | `AutoCloseable` and try-with-resources |
| data attached to an object | a field, or a `HashMap` entry that your code removes |

These replacements retain entries or clean up at explicit times; they do not notify you when an object is collected.

```java
static void exampleReferences() throws Exception {
    LinkedHashMap<String, String> cache = new LinkedHashMap<>() {
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) { return size() > 1; }
    };
    cache.put("a", "1"); cache.put("b", "2"); System.out.println(cache.size());
    try (Closer c = new Closer()) { System.out.println("open"); }
    HashMap<String, String> attached = new HashMap<>();
    attached.put("key", "data"); attached.remove("key"); System.out.println(attached.size());
}
```

The `Closer` helper is in the [shared fixture](../../tests/fixtures/ExplanationReplacements.java).
