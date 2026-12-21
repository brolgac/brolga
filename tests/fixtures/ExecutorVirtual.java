import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A handler's fan-out on the thread-per-task executor: submit, join, close. A task still running
 * when {@code main} returns is dropped, since a virtual thread does not keep the program alive.
 */
public class ExecutorVirtual {
    static String fetch(int n) throws InterruptedException {
        Thread.sleep(40 - n * 3);
        return "item" + n + (Thread.currentThread().isVirtual() ? " on a virtual thread" : "");
    }

    public static void main(String[] args) throws Exception {
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                int n = i;
                futures.add(executor.submit(() -> fetch(n)));
            }
            for (Future<String> future : futures) {
                System.out.println(future.get());
            }
        }

        StringBuffer log = new StringBuffer();
        ExecutorService closing = Executors.newVirtualThreadPerTaskExecutor();
        for (int i = 0; i < 4; i++) {
            closing.execute(() -> {
                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
                log.append('.');
            });
        }
        closing.close();
        System.out.println("close waited: " + log + " " + closing.isTerminated());
        try {
            closing.submit(() -> 1);
        } catch (RejectedExecutionException e) {
            System.out.println("rejected");
        }

        ExecutorService stopping = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("worker-", 1).factory());
        AtomicBoolean started = new AtomicBoolean();
        Future<String> sleeper = stopping.submit(() -> {
            started.set(true);
            try {
                Thread.sleep(60_000);
                return "slept";
            } catch (InterruptedException e) {
                return Thread.currentThread().getName() + " interrupted";
            }
        });
        while (!started.get()) {
            Thread.sleep(1);
        }
        System.out.println("never started " + stopping.shutdownNow().size());
        System.out.println(sleeper.get());

        ExecutorService open = Executors.newVirtualThreadPerTaskExecutor();
        open.submit(() -> {
            Thread.sleep(60_000);
            System.out.println("not printed");
            return null;
        });
        System.out.println("main returns");
    }
}
