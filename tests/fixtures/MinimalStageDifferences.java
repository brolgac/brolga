import java.util.concurrent.CompletableFuture;

/**
 * The future anyOf returns for one minimal stage: the documentation says only that it is a new
 * future completed when the given one completes.
 */
public class MinimalStageDifferences {
    public static void main(String[] args) {
        CompletableFuture<String> done = (CompletableFuture<String>) CompletableFuture.completedStage("first");
        CompletableFuture<String> pending = new CompletableFuture<>();
        CompletableFuture<String> minimal = (CompletableFuture<String>) pending.minimalCompletionStage();
        CompletableFuture<Object> fromDone = CompletableFuture.anyOf(done);
        System.out.println("a completed stage: " + fromDone.join());
        CompletableFuture<Object> fromPending = CompletableFuture.anyOf(minimal);
        System.out.println("a pending stage, done: " + fromPending.isDone());
        pending.complete("second");
        System.out.println("a pending stage: " + fromPending.join());
        System.out.println("a plain future: " + (fromPending.getClass() == CompletableFuture.class));
    }
}
