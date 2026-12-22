# CompletableFuture

This library has most `CompletableFuture` methods but lacks `delayedExecutor`, which needs scheduled execution.

```java
static void exampleCompletableFuture() throws Exception {
    System.out.println(CompletableFuture.completedFuture("done").thenApply(String::length).toCompletableFuture().join());
    System.out.println(CompletableFuture.<String>failedFuture(new IllegalArgumentException("bad")).handle((value, error) -> error != null).join());
}
```
