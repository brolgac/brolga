import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The class name a single-thread executor's text shows. */
public class ExecutorNames {
    public static void main(String[] args) {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        System.out.println(pool.toString().split("[@\\[]")[0]);
        pool.shutdown();
    }
}
