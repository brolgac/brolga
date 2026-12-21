# CompletionService

This library does not have `ExecutorCompletionService`.

Use `ExecutorService.submit` and keep its `Future` values if reading results in submission order is enough. For independent processing without a guaranteed order, attach `whenComplete` callbacks to `CompletableFuture` tasks and wait for the dependent stages before exiting. Callbacks are not a completion-order queue and may overlap on a JVM.

```java
static void exampleCompletionService() throws Exception {
    ExecutorService one = Executors.newSingleThreadExecutor();
    try {
        Future<Integer> answer = one.submit(() -> 7); System.out.println(answer.get());
        CompletableFuture.completedFuture(8).whenComplete((v, e) -> System.out.println(v)).join();
    } finally { one.shutdown(); }
}
```
