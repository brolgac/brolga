import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

// A thread-per-task factory whose thread throws before it calls the task.
public class WrappingThreadFactory {
    public static void main(String[] args) throws Exception {
        ExecutorService pool = Executors.newThreadPerTaskExecutor(task -> {
            Thread thread = new Thread(() -> {
                throw new IllegalStateException("before the task");
            });
            thread.setUncaughtExceptionHandler((t, e) -> System.out.println(e.getMessage()));
            return thread;
        });
        pool.execute(() -> {});
        pool.shutdown();
        System.out.println("terminated: " + pool.awaitTermination(2, TimeUnit.SECONDS));
    }
}
