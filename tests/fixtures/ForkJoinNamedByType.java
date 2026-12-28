import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;

/** A program that names the fork/join classes only in type tests still sees them. */
public class ForkJoinNamedByType {
    public static void main(String[] args) throws Exception {
        var executor = new CompletableFuture<>().defaultExecutor();
        System.out.println("pool " + (executor instanceof ForkJoinPool));
        System.out.println("worker " + CompletableFuture
                .supplyAsync(() -> Thread.currentThread() instanceof ForkJoinWorkerThread).get());
    }
}
