import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Waits on futures that nothing can complete, a pool that is never shut down, and a pool closed
 * by its own task.
 */
public class FutureDeadlock {
    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "future" -> {
                Thread done = new Thread(() -> {});
                done.start();
                new CompletableFuture<String>().join();
            }
            case "forgotten" -> {
                ExecutorService pool = Executors.newFixedThreadPool(2);
                System.out.println(pool.submit(() -> "ran").get());
            }
            case "self" -> {
                ExecutorService pool = Executors.newSingleThreadExecutor();
                Future<?> outer = pool.submit(() -> {
                    pool.submit(() -> {}).get();
                    return null;
                });
                outer.get();
            }
            case "close" -> {
                ExecutorService pool = Executors.newSingleThreadExecutor();
                pool.submit(pool::close).get();
            }
            default -> throw new IllegalArgumentException(args[0]);
        }
    }
}
