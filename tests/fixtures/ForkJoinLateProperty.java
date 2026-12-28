import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * The common pool's properties count as they were when the pool was first used. The environment
 * variable FIRST says how the program sets them before that; afterwards it sets, changes and
 * clears them, and nothing changes.
 */
public class ForkJoinLateProperty {
    static final String PREFIX = "java.util.concurrent.ForkJoinPool.common.";

    static void report(String when) {
        var pool = ForkJoinPool.commonPool();
        int parallelism = pool.getParallelism();
        String change;
        try {
            pool.setParallelism(parallelism);
            change = "allowed";
        } catch (UnsupportedOperationException e) {
            change = "refused";
        }
        System.out.println(when + ": parallelism " + parallelism + ", setParallelism " + change);
    }

    /** How many tasks can block at once, up to a few. */
    static void spares() throws InterruptedException {
        var release = new CountDownLatch(1);
        var out = new StringBuilder("blocks:");
        for (int i = 0; i < 6; i++) {
            var said = new LinkedBlockingQueue<String>();
            ForkJoinPool.commonPool().execute(() -> {
                try {
                    ForkJoinPool.managedBlock(new ForkJoinPool.ManagedBlocker() {
                        @Override
                        public boolean isReleasable() {
                            return false;
                        }
                        @Override
                        public boolean block() throws InterruptedException {
                            said.add("B");
                            release.await();
                            return true;
                        }
                    });
                } catch (RejectedExecutionException e) {
                    said.add("R");
                } catch (InterruptedException e) {
                    said.add("interrupted");
                }
            });
            String word = said.poll(20, TimeUnit.SECONDS);
            out.append(' ').append(word);
            if (!"B".equals(word)) {
                break;
            }
        }
        System.out.println(out);
        release.countDown();
    }

    public static void main(String[] args) throws Exception {
        String first = System.getenv("FIRST");
        String[] parts = (first == null ? "none" : first).split(",");
        switch (parts[0]) {
            case "none" -> {}
            case "cleared" -> {
                System.setProperty(PREFIX + "parallelism", "2");
                System.clearProperty(PREFIX + "parallelism");
            }
            default -> System.setProperty(PREFIX + "parallelism", parts[0]);
        }
        if (parts.length > 1) {
            System.setProperty(PREFIX + "maximumSpares", parts[1]);
        }
        String use = System.getenv("USE");
        switch (use == null ? "commonPool" : use) {
            case "constructor" -> new ForkJoinPool(1).shutdown();
            case "future" -> CompletableFuture.completedFuture(1);
            case "async" -> CompletableFuture.runAsync(() -> {}).get();
            default -> ForkJoinPool.commonPool();
        }
        System.setProperty(PREFIX + "parallelism", "7");
        System.setProperty(PREFIX + "maximumSpares", "0");
        System.setProperty(PREFIX + "threadFactory", "NoSuchFactory");
        report("set");
        System.setProperty(PREFIX + "parallelism", "junk");
        System.clearProperty(PREFIX + "maximumSpares");
        report("changed");
        System.clearProperty(PREFIX + "parallelism");
        System.clearProperty(PREFIX + "threadFactory");
        report("cleared");
        if (parts.length > 1) {
            spares();
        }
    }
}
