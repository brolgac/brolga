# ForkJoin

This library does not have `ForkJoinPool`, `ForkJoinTask`, `RecursiveTask` or `RecursiveAction`.

Call a recursive method directly instead of forking its subtasks. Java threads take turns on one processor core here, so fork/join would not make it faster. For independent tasks, use a fixed pool and close it after reading the results:

```java
static void exampleForkJoin() throws Exception {
    int[] a = {1, 2, 3, 4};
    System.out.println(sum(a, 0, 2) + sum(a, 2, 4));
    try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
        for (Future<Integer> answer : pool.invokeAll(List.<Callable<Integer>>of(() -> 2, () -> 3))) {
            System.out.println(answer.get());
        }
    }
}
```

The `sum` helper is in the [shared fixture](../../tests/fixtures/ExplanationReplacements.java).
