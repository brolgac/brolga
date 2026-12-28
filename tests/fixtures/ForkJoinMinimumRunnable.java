import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

/**
 * When a blocked worker gets a spare, is let be, or is refused: minimumRunnable of 0, 1, the
 * parallelism, more than the maximum and negative, at and below the maximum, with and without
 * saturate. "B" is a block that went ahead, "R" a refused one, "-" a task that no thread took.
 */
public class ForkJoinMinimumRunnable {
    static ForkJoinPool pool(int parallelism, int max, int min,
            Predicate<? super ForkJoinPool> saturate) {
        return new ForkJoinPool(parallelism, ForkJoinPool.defaultForkJoinWorkerThreadFactory, null,
                false, 0, max, min, saturate, 60, TimeUnit.SECONDS);
    }

    static ForkJoinPool.ManagedBlocker on(CountDownLatch release, LinkedBlockingQueue<String> said) {
        return new ForkJoinPool.ManagedBlocker() {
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
        };
    }

    static String next(LinkedBlockingQueue<String> said, boolean expected) throws InterruptedException {
        // A task that no thread takes is all that waits the short time.
        String word = said.poll(expected ? 20_000 : 500, TimeUnit.MILLISECONDS);
        return word == null ? "-" : word;
    }

    /** Whether the next task finds no thread: a full pool that asks for no spare. */
    static boolean unrun(int parallelism, int min, int task) {
        return min <= 0 && task >= parallelism;
    }

    /**
     * Has the pool start as many threads as its parallelism, and leaves them idle: with fewer, a
     * JVM's next answer depends on how soon it makes another.
     */
    static void startAll(ForkJoinPool pool, int parallelism) {
        var in = new AtomicInteger();
        var tasks = new ArrayList<ForkJoinTask<?>>();
        for (int i = 0; i < parallelism; i++) {
            tasks.add(pool.submit(() -> {
                in.incrementAndGet();
                while (in.get() < parallelism) {
                    nap();
                }
            }));
        }
        for (var task : tasks) {
            task.join();
        }
        // Time for each to find no more work and wait.
        for (int i = 0; i < 30; i++) {
            nap();
        }
    }

    /** One task after another blocks, and the earlier ones stay blocked. */
    static void oneByOne(int parallelism, int max, int min, Boolean saturated) throws Exception {
        var asked = new AtomicInteger();
        var pool = pool(parallelism, max, min, saturated == null ? null : p -> {
            asked.incrementAndGet();
            return saturated;
        });
        startAll(pool, parallelism);
        var release = new CountDownLatch(1);
        var out = new StringBuilder("p " + parallelism + " max " + max + " min " + min
                + " saturate " + saturated + ":");
        for (int i = 0; i < max + 2; i++) {
            var said = new LinkedBlockingQueue<String>();
            pool.execute(() -> {
                try {
                    ForkJoinPool.managedBlock(on(release, said));
                } catch (RejectedExecutionException e) {
                    said.add("R");
                } catch (InterruptedException e) {
                    said.add("interrupted");
                }
            });
            // With every thread blocked and no refusal, the next task waits.
            boolean full = unrun(parallelism, min, i) || Boolean.TRUE.equals(saturated) && i >= max;
            String word = next(said, !full);
            out.append(' ').append(word);
            if (word.equals("-")) {
                break;
            }
        }
        System.out.println(out + " asked " + asked);
        release.countDown();
        pool.shutdown();
        System.out.println(pool.awaitTermination(10, TimeUnit.SECONDS));
    }

    /**
     * Workers block at once, are released and stay busy, then block one after another: the
     * unblocked ones are counted against the minimum, however many there are.
     */
    static void busyOthers(int threads, int min) throws Exception {
        var pool = pool(1, threads, min, null);
        var first = new CountDownLatch(1);
        var second = new CountDownLatch(1);
        var finished = new AtomicBoolean();
        var go = new ArrayList<Semaphore>();
        var all = new ArrayList<LinkedBlockingQueue<String>>();
        var out = new StringBuilder("threads " + threads + " min " + min + ":");
        for (int i = 0; i < threads; i++) {
            var turn = new Semaphore(0);
            var said = new LinkedBlockingQueue<String>();
            pool.execute(() -> {
                try {
                    ForkJoinPool.managedBlock(on(first, said));
                } catch (RejectedExecutionException e) {
                    said.add("R");
                } catch (InterruptedException e) {
                    said.add("interrupted");
                }
                said.add("free");
                // Sleeping and spinning are no managed waits.
                while (!turn.tryAcquire()) {
                    nap();
                }
                try {
                    ForkJoinPool.managedBlock(on(second, said));
                } catch (RejectedExecutionException e) {
                    said.add("R");
                } catch (InterruptedException e) {
                    said.add("interrupted");
                }
                while (!finished.get()) {
                    nap();
                }
            });
            String word = next(said, min > 0 || i == 0);
            out.append(' ').append(word);
            // A task still queued runs in the end, and needs its turn too.
            go.add(turn);
            if (word.equals("-")) {
                break;
            }
            all.add(said);
        }
        first.countDown();
        for (var said : all) {
            while (!next(said, true).equals("free")) {
                // The refused one has said so already.
            }
        }
        out.append(" then");
        for (int i = 0; i < all.size(); i++) {
            go.get(i).release();
            out.append(' ').append(next(all.get(i), true));
        }
        System.out.println(out);
        finished.set(true);
        second.countDown();
        for (var turn : go) {
            turn.release();
        }
        pool.shutdown();
        System.out.println(pool.awaitTermination(10, TimeUnit.SECONDS));
    }

    static void nap() {
        try {
            Thread.sleep(1);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    /** A wait for a future is a managed one: its subtask needs the spare. */
    static void waitForFuture(int parallelism, int max, int min) throws Exception {
        var pool = pool(parallelism, max, min, null);
        var said = new LinkedBlockingQueue<String>();
        var future = new CompletableFuture<String>();
        pool.execute(() -> {
            said.add("in");
            try {
                said.add(future.get());
            } catch (RejectedExecutionException e) {
                said.add("R");
            } catch (Exception e) {
                said.add(e.toString());
            }
        });
        var out = new StringBuilder("future p " + parallelism + " max " + max + " min " + min + ": ");
        out.append(next(said, true));
        boolean full = min <= 0 && parallelism == 1;
        out.append(' ').append(next(said, parallelism == 1 && max == 1 && min > 0));
        pool.execute(() -> said.add("other"));
        out.append(' ').append(next(said, !full && !(max == 1 && min > 0) || max == 1 && min > 0));
        System.out.println(out);
        future.complete("got");
        pool.shutdown();
        System.out.println(pool.awaitTermination(10, TimeUnit.SECONDS));
    }

    public static void main(String[] args) throws Exception {
        for (int parallelism : new int[] {1, 2, 3}) {
            for (int extra : new int[] {0, 2}) {
                int max = parallelism + extra;
                // With three threads, the larger minimums depend on timing on a JVM.
                boolean varies = parallelism == 3;
                for (int min : new int[] {-1, 0, 1, parallelism, max + 3}) {
                    if (!varies || min <= 1) {
                        oneByOne(parallelism, max, min, null);
                    }
                }
                for (int min : new int[] {0, 1, max + 3}) {
                    if (!varies || min <= 1) {
                        oneByOne(parallelism, max, min, false);
                        oneByOne(parallelism, max, min, true);
                    }
                }
            }
        }
        for (int threads : new int[] {2, 3}) {
            for (int min : new int[] {0, 1, 2, 3, 4}) {
                busyOthers(threads, min);
            }
        }
        for (int parallelism : new int[] {1, 2}) {
            for (int extra : new int[] {0, 1}) {
                for (int min : new int[] {0, 1, 2}) {
                    waitForFuture(parallelism, parallelism + extra, min);
                }
            }
        }
    }
}
