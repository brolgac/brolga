import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Futures and stages in a program that starts no task: completing, chaining, waiting for a done
 * future and a timed wait all stay in their one-thread form, so it links none of the scheduler.
 * With an argument it waits for a future nothing can complete.
 */
public class FuturesWithoutTasks {
    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            waitForGood();
        }
        System.out.println(CompletableFuture.completedFuture("a").thenApply(s -> s + "b").join());

        CompletableFuture<Integer> pending = new CompletableFuture<>();
        CompletableFuture<Integer> doubled = pending.thenApply(n -> n * 2);
        pending.complete(21);
        System.out.println(doubled.get() + " " + doubled.getNow(0));
        System.out.println(CompletableFuture.allOf(pending, doubled).thenApply(v -> "all").join());
        System.out.println(CompletableFuture.supplyAsync(() -> "direct", Runnable::run).join());

        FutureTask<String> task = new FutureTask<>(() -> "task");
        task.run();
        System.out.println(task.get());

        try {
            new CompletableFuture<String>().get(2, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            System.out.println("timed out");
        }
        try {
            new FutureTask<>(() -> "never run").get(2, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            System.out.println("timed out");
        }
    }

    private static void waitForGood() {
        System.out.println("waiting");
        new CompletableFuture<String>().join();
    }
}
