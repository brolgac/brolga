import java.util.concurrent.ForkJoinPool;

/** Missing: fork/join executors and tasks. */
public class ForkJoin {
    public static void main(String[] args) {
        ForkJoinPool pool = new ForkJoinPool();
        pool.shutdown();
    }
}
