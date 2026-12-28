import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;

/** A system property that names a class for the common pool is refused when the pool is made. */
public class ForkJoinRefused {
    public static void main(String[] args) {
        try {
            if (args.length > 0) {
                System.setProperty("java.util.concurrent.ForkJoinPool.common.threadFactory", "Mine");
            }
            System.out.println(ForkJoinPool.commonPool().getParallelism() > 0);
        } catch (UnsupportedOperationException e) {
            System.out.println(e.getMessage());
        }
        try {
            CompletableFuture.supplyAsync(() -> 1).join();
            System.out.println("ran");
        } catch (UnsupportedOperationException e) {
            System.out.println("supplyAsync refused");
        }
    }
}
