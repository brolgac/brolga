import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.Executors;

/** Missing: {@code ExecutorCompletionService} and companion concurrency helpers. */
public class ConcurrentExtras {
    public static void main(String[] args) {
        new ExecutorCompletionService<Void>(Executors.newSingleThreadExecutor());
    }
}
