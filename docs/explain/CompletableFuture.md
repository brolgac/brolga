# CompletableFuture

This library has most `CompletableFuture` methods but lacks `delayedExecutor`, `completedStage`, `failedStage` and `minimalCompletionStage`.

| Missing | Use instead |
| --- | --- |
| `completedStage(value)` | `CompletableFuture.completedFuture(value)` |
| `failedStage(error)` | `CompletableFuture.failedFuture(error)` |

These return mutable futures, unlike the minimal stages; code that completes or inspects them can behave differently. `minimalCompletionStage` has no equivalent. `delayedExecutor` needs scheduled execution.

```java
static void exampleCompletableFuture() throws Exception {
    System.out.println(CompletableFuture.completedFuture("done").thenApply(String::length).toCompletableFuture().join());
    System.out.println(CompletableFuture.<String>failedFuture(new IllegalArgumentException("bad")).handle((value, error) -> error != null).join());
}
```
