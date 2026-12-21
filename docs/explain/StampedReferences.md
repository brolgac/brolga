# StampedReferences

This library does not have `AtomicStampedReference` or `AtomicMarkableReference`.

When you control the value type, put the reference and stamp or mark in one immutable holder inside an `AtomicReference`; replace the whole holder with `compareAndSet`. A separate atomic for each field would not preserve a consistent pair.

```java
static void exampleStampedReferences() throws Exception {
    AtomicReference<Pair> pair = new AtomicReference<>(new Pair("v", 1));
    Pair before = pair.get();
    System.out.println(pair.compareAndSet(before, new Pair("v", 2)));
}
```

The `Pair` helper is in the [shared fixture](../../tests/fixtures/ExplanationReplacements.java).
