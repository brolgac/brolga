import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

// A fixed pool whose factory makes no thread.
public class NullThreadFactory {
    public static void main(String[] args) {
        ExecutorService pool = Executors.newFixedThreadPool(1, task -> null);
        try {
            pool.execute(() -> {});
            System.out.println("accepted, queued: " + pool.shutdownNow().size());
        } catch (RejectedExecutionException e) {
            System.out.println("RejectedExecutionException");
        }
    }
}
