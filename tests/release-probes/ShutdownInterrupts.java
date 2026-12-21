import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

// Whether shutdown calls interrupt on an idle pool thread.
public class ShutdownInterrupts {
    static int interrupts;
    static Thread worker;

    public static void main(String[] args) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(1, task -> worker = new Thread(task) {
            @Override
            public void interrupt() {
                interrupts++;
                super.interrupt();
            }
        });
        pool.submit(() -> {}).get();
        long end = System.nanoTime() + 10_000_000_000L;
        while (worker.getState() != Thread.State.WAITING && System.nanoTime() < end) {
            Thread.sleep(10);
        }
        System.out.println("idle: " + (worker.getState() == Thread.State.WAITING));
        pool.shutdown();
        System.out.println("terminated: " + pool.awaitTermination(2, TimeUnit.SECONDS));
        System.out.println("interrupt was called: " + (interrupts > 0));
    }
}
