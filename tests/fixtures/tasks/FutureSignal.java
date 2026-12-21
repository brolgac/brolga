import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** A signal arrives while {@code main} waits in {@code get} for a task that sleeps. */
public class FutureSignal {
    public static void main(String[] args) throws Exception {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook ran")));
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        Future<?> sleeping = executor.submit(() -> {
            System.out.println("ready");
            try {
                Thread.sleep(60_000);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
        sleeping.get();
        System.out.println("not printed");
    }
}
