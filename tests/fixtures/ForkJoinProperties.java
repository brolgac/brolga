import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;

/** The common pool's parallelism and spare threads, set by system properties. */
public class ForkJoinProperties {
    public static void main(String[] args) throws Exception {
        var set = System.getProperty("java.util.concurrent.ForkJoinPool.common.parallelism");
        int parallelism = ForkJoinPool.getCommonPoolParallelism();
        boolean byDefault = parallelism == Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
        System.out.println("property " + set + ": " + (byDefault ? "default" : parallelism));
        if ("0".equals(set)) {
            // A JVM's pool then has no worker, and runs a task only on a thread that joins it.
            System.out.println("joined: " + ForkJoinTask.adapt(() -> "ran").fork().get());
            return;
        }
        // A latch, so that only a worker can run the task: a JVM may run one that is joined from
        // outside on the joining thread, which the limit on spare threads does not reach.
        var result = new AtomicReference<String>();
        var done = new CountDownLatch(1);
        ForkJoinPool.commonPool().execute(() -> {
            result.set(block());
            done.countDown();
        });
        done.await();
        System.out.println("blocking: " + result.get());
    }

    static String block() {
        try {
            ForkJoinPool.managedBlock(new ForkJoinPool.ManagedBlocker() {
                @Override
                public boolean block() {
                    return true;
                }

                @Override
                public boolean isReleasable() {
                    return false;
                }
            });
            return "ran";
        } catch (InterruptedException | RejectedExecutionException e) {
            return e.getClass().getSimpleName();
        }
    }
}
