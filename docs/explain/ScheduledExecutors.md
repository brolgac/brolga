# ScheduledExecutors

This library does not have scheduled executors or `CompletableFuture.delayedExecutor`.

For one delay in a worker you control, call `Thread.sleep(delayMillis)` before its work. This occupies that worker and does not provide periodic scheduling, cancellation, or a `ScheduledFuture`.

```java
static void exampleScheduledExecutors() throws Exception {
    Thread.sleep(1);
    System.out.println("delayed");
}
```
