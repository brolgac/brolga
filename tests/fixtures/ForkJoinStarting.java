import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Factories and starts that wait, give nothing or throw, at the maximum: what the pool allows
 * afterwards. "B" is a block that went ahead, "R" a refused one.
 */
public class ForkJoinStarting {
    static final class Waiting extends ForkJoinWorkerThread {
        static final CountDownLatch DONE = new CountDownLatch(1);
        Waiting(ForkJoinPool pool) {
            super(pool);
        }
        @Override
        public void start() {
            System.out.println("start called");
            super.start();
            try {
                DONE.await();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
    }

    static final class Throwing extends ForkJoinWorkerThread {
        Throwing(ForkJoinPool pool) {
            super(pool);
        }
        @Override
        public void start() {
            throw new IllegalStateException("start");
        }
    }

    static ForkJoinPool pool(ForkJoinPool.ForkJoinWorkerThreadFactory factory, int max) {
        return new ForkJoinPool(1, factory, null, false, 0, max, 1, null, 60, TimeUnit.SECONDS);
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

    /** Tasks block one after another until one is refused. */
    static void allows(String what, ForkJoinPool pool) throws InterruptedException {
        var release = new CountDownLatch(1);
        var out = new StringBuilder(what + ":");
        String word;
        do {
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
            word = said.poll(20, TimeUnit.SECONDS);
            out.append(' ').append(word);
        } while ("B".equals(word));
        System.out.println(out + " size " + pool.getPoolSize());
        release.countDown();
        pool.shutdown();
        System.out.println(pool.awaitTermination(10, TimeUnit.SECONDS));
    }

    static void sleep() {
        try {
            Thread.sleep(50);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    public static void main(String[] args) throws Exception {
        // A start of the program's own is not called.
        var waiting = pool(Waiting::new, 2);
        waiting.submit(() -> {
            var release = new CountDownLatch(0);
            try {
                ForkJoinPool.managedBlock(on(release, new LinkedBlockingQueue<>()));
                System.out.println("blocked");
            } finally {
                Waiting.DONE.countDown();
            }
            return null;
        }).get();
        allows("waiting start", waiting);
        allows("throwing start", pool(Throwing::new, 3));
        allows("waiting factory", pool(p -> {
            sleep();
            return new ForkJoinWorkerThread(p) {};
        }, 3));

        // The first worker's factory fails or gives nothing; the pool counts no thread for it.
        for (String first : new String[] {"nothing", "throws"}) {
            var calls = new AtomicInteger();
            var pool = pool(p -> {
                if (calls.incrementAndGet() == 1) {
                    if (first.equals("throws")) {
                        throw new IllegalStateException("factory");
                    }
                    return null;
                }
                return new ForkJoinWorkerThread(p) {};
            }, 2);
            try {
                pool.execute(() -> System.out.println("ran the first"));
                System.out.println("submitted");
            } catch (IllegalStateException e) {
                System.out.println(e.getMessage());
            }
            System.out.println("size " + pool.getPoolSize());
            pool.execute(() -> {});
            pool.awaitQuiescence(10, TimeUnit.SECONDS);
            allows(first + " first", pool);
        }

        // The spare's factory gives nothing or throws: the wait goes on, or gets what was thrown.
        for (String spare : new String[] {"nothing", "throws", "error"}) {
            var calls = new AtomicInteger();
            var pool = pool(p -> {
                if (calls.incrementAndGet() == 2) {
                    if (spare.equals("throws")) {
                        throw new IllegalStateException("factory");
                    }
                    if (spare.equals("error")) {
                        throw new OutOfMemoryError("factory");
                    }
                    return null;
                }
                return new ForkJoinWorkerThread(p) {};
            }, 2);
            pool.submit(() -> {
                try {
                    ForkJoinPool.managedBlock(on(new CountDownLatch(0), new LinkedBlockingQueue<>()));
                    System.out.println(spare + " spare: blocked, size " + pool.getPoolSize());
                } catch (Throwable thrown) {
                    System.out.println(spare + " spare: " + thrown.getMessage() + ", size "
                            + pool.getPoolSize());
                }
                return null;
            }).get();
        }

        // A thread started by the factory, and one handed out twice, cannot be started again.
        var started = pool(p -> {
            var worker = new ForkJoinWorkerThread(p) {};
            worker.start();
            return worker;
        }, 2);
        try {
            started.execute(() -> {});
        } catch (IllegalThreadStateException e) {
            System.out.println("started by the factory, size " + started.getPoolSize());
        }
        var kept = new ForkJoinWorkerThread[1];
        var twice = pool(p -> kept[0] != null ? kept[0] : (kept[0] = new ForkJoinWorkerThread(p) {}), 2);
        twice.submit(() -> {
            try {
                ForkJoinPool.managedBlock(on(new CountDownLatch(0), new LinkedBlockingQueue<>()));
            } catch (IllegalThreadStateException e) {
                System.out.println("handed out twice, size " + twice.getPoolSize());
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }).get();
    }
}
