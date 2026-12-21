# JMX

This library does not have JMX or `java.lang.management`.

Application-owned counters such as `AtomicLong` can be reported directly, but they cannot replace JVM management beans or remote JMX. Run those uses on a JVM.

```java
static void exampleJMX() throws Exception {
    AtomicLong countLong = new AtomicLong(); System.out.println(countLong.incrementAndGet());
}
```

https://github.com/brolgac/brolga/blob/main/docs/decisions/0003-closed-world-declines.md
