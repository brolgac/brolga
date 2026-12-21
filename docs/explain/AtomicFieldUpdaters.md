# AtomicFieldUpdaters

This library does not have the three `Atomic*FieldUpdater` classes.

When you own the class, use an `AtomicInteger`, `AtomicLong` or `AtomicReference` field instead of a primitive or reference field updated by name. This changes the field type and layout, so it only fits code you can edit.

```java
static void exampleAtomicFieldUpdaters() throws Exception {
    AtomicInteger count = new AtomicInteger(); System.out.println(count.incrementAndGet());
    AtomicLong countLong = new AtomicLong(); System.out.println(countLong.incrementAndGet());
}
```
