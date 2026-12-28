# ForkJoin

This library has `ForkJoinPool`, `ForkJoinTask`, `RecursiveTask` and `RecursiveAction`. It does not have `CountedCompleter`, or `ForkJoinPool`'s scheduled methods such as `schedule` and `scheduleAtFixedRate`.

Instead of a `CountedCompleter`, fork the subtasks and join them, as a `RecursiveTask` or with `invokeAll`. Instead of a scheduled method, start a thread that sleeps first:

```java
static void exampleForkJoin() throws Exception {
    int[] a = {1, 2, 3, 4};
    ForkJoinTask<Integer> low = ForkJoinTask.adapt(() -> sum(a, 0, 2));
    ForkJoinTask<Integer> high = ForkJoinTask.adapt(() -> sum(a, 2, 4));
    ForkJoinTask.invokeAll(low, high);
    System.out.println(low.join() + high.join());
    Thread later = Thread.ofVirtual().start(() -> {
        try {
            Thread.sleep(10);
            System.out.println("later");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    });
    later.join();
}
```

The `sum` helper is in the [shared fixture](../../tests/fixtures/ExplanationReplacements.java).
