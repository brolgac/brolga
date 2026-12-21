# Unsafe

This compiler does not provide `sun.misc.Unsafe` or other JDK internals.

Use ordinary fields, arrays and supported atomics such as `AtomicInteger` for their documented operations. Native memory needs the planned foreign function API or a JVM; those operations have different access and lifetime rules.

```java
static void exampleUnsafe() throws Exception {
    AtomicInteger count = new AtomicInteger(); System.out.println(count.incrementAndGet());
}
```

https://github.com/brolgac/brolga/blob/main/docs/decisions/0003-closed-world-declines.md
