import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

// A thread-per-task factory that hands out one thread twice.
public class FactorySameThread {
    static Thread only;

    public static void main(String[] args) throws Exception {
        ExecutorService pool = Executors.newThreadPerTaskExecutor(
                task -> only == null ? only = new Thread(task) : only);
        pool.execute(() -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            System.out.println("first task ran");
        });
        try {
            pool.execute(() -> {});
        } catch (IllegalThreadStateException e) {
            System.out.println("second task refused");
        }
        pool.shutdown();
        boolean terminated = pool.awaitTermination(50, TimeUnit.MILLISECONDS);
        System.out.println("terminated before the first task ended: " + terminated);
        only.join();
    }
}
