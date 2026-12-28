import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.RecursiveAction;
import java.util.concurrent.TimeUnit;

/**
 * Waits of a pool that nothing can end: {@code cycle} joins two tasks to each other,
 * {@code unforked} joins a task nobody forked, {@code latch} waits for a latch nothing counts
 * down. A JVM waits for good.
 */
public class ForkJoinDeadlock {
    static final class Waits extends RecursiveAction {
        ForkJoinTask<?> other;

        @Override
        protected void compute() {
            other.join();
        }
    }

    public static void main(String[] args) {
        // Idle workers leave soon, so that the report does not wait out the default 60 seconds.
        var pool = new ForkJoinPool(1, ForkJoinPool.defaultForkJoinWorkerThreadFactory, null, false,
                0, 256, 1, null, 1, TimeUnit.MILLISECONDS);
        switch (args[0]) {
            case "cycle" -> {
                var first = new Waits();
                var second = new Waits();
                first.other = second;
                second.other = first;
                pool.invoke(first);
            }
            case "unforked" -> pool.invoke(ForkJoinTask.adapt(() -> new Waits().join()));
            default -> pool.invoke(ForkJoinTask.adapt(() -> {
                try {
                    new CountDownLatch(1).await();
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            }));
        }
        System.out.println("returned");
    }
}
