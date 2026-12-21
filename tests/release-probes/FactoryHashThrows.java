import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

// A thread-per-task factory whose threads throw from hashCode.
public class FactoryHashThrows {
    public static void main(String[] args) throws Exception {
        ExecutorService pool = Executors.newThreadPerTaskExecutor(task -> new Thread(task) {
            @Override
            public int hashCode() {
                throw new IllegalStateException("hashCode");
            }
        });
        try {
            pool.execute(() -> System.out.println("task ran"));
        } catch (IllegalStateException e) {
            System.out.println("execute threw " + e.getMessage());
        }
        pool.shutdown();
        System.out.println("terminated: " + pool.awaitTermination(2, TimeUnit.SECONDS));
    }
}
