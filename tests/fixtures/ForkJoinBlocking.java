import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;

/** managedBlock's calls, and which waits let another worker stand in. */
public class ForkJoinBlocking {
    static final class Script implements ForkJoinPool.ManagedBlocker {
        final List<String> log = new ArrayList<>();
        final int releasableAfter;
        final int blocksUntilTrue;
        int asks;
        int blocks;
        Script(int releasableAfter, int blocksUntilTrue) {
            this.releasableAfter = releasableAfter;
            this.blocksUntilTrue = blocksUntilTrue;
        }
        @Override
        public boolean isReleasable() {
            boolean answer = ++asks > releasableAfter;
            log.add("r:" + answer);
            return answer;
        }
        @Override
        public boolean block() {
            boolean answer = ++blocks >= blocksUntilTrue;
            log.add("b:" + answer);
            return answer;
        }
    }

    static ForkJoinPool.ManagedBlocker never() {
        return new ForkJoinPool.ManagedBlocker() {
            @Override
            public boolean block() {
                return true;
            }
            @Override
            public boolean isReleasable() {
                return false;
            }
        };
    }

    static String limited(boolean saturated, Runnable body) {
        var pool = new ForkJoinPool(1, ForkJoinPool.defaultForkJoinWorkerThreadFactory, null, false, 0, 1, 1,
                saturated ? p -> true : null, 1, TimeUnit.HOURS);
        try {
            pool.invoke(ForkJoinTask.adapt(body));
            return "ok";
        } catch (RejectedExecutionException e) {
            return "rejected";
        } finally {
            pool.shutdown();
        }
    }

    public static void main(String[] args) throws Exception {
        var pool = new ForkJoinPool(1);
        for (int[] script : new int[][] {{0, 1}, {1, 1}, {9, 1}, {9, 3}, {2, 9}}) {
            var outside = new Script(script[0], script[1]);
            ForkJoinPool.managedBlock(outside);
            System.out.println("outside " + outside.log);
        }
        // A pool may ask again before it blocks, when its number of workers changes meanwhile.
        for (int[] script : new int[][] {{0, 1}, {9, 1}}) {
            var inside = new Script(script[0], script[1]);
            pool.submit(() -> {
                ForkJoinPool.managedBlock(inside);
                return 0;
            }).get();
            while (inside.log.size() > 1 && inside.log.get(0).equals("r:false") && inside.log.get(1).equals("r:false")) {
                inside.log.remove(0);
            }
            System.out.println("inside " + inside.log);
        }
        try {
            ForkJoinPool.managedBlock(new ForkJoinPool.ManagedBlocker() {
                @Override
                public boolean isReleasable() {
                    return false;
                }
                @Override
                public boolean block() throws InterruptedException {
                    throw new InterruptedException("from block");
                }
            });
        } catch (InterruptedException e) {
            System.out.println("thrown " + e.getMessage());
        }

        var latch = new CountDownLatch(1);
        System.out.println(pool.submit(() -> {
            ForkJoinTask.adapt(latch::countDown).fork();
            ForkJoinPool.managedBlock(new ForkJoinPool.ManagedBlocker() {
                @Override
                public boolean isReleasable() {
                    return latch.getCount() == 0;
                }
                @Override
                public boolean block() throws InterruptedException {
                    latch.await();
                    return true;
                }
            });
            return "released, size " + pool.getPoolSize();
        }).get());

        for (var kind : new String[] {"latch", "semaphore", "lock", "cf.join", "queue.take", "future.get",
            "condition"}) {
            var other = new ForkJoinPool(1);
            var gate = new CountDownLatch(1);
            var future = new CompletableFuture<Integer>();
            var queue = new LinkedBlockingQueue<Integer>();
            var permits = new Semaphore(0);
            var lock = new ReentrantLock();
            var signalled = lock.newCondition();
            var held = new Semaphore(0);
            var release = new CountDownLatch(1);
            if (kind.equals("lock")) {
                var holder = new Thread(() -> {
                    lock.lock();
                    held.release();
                    try {
                        release.await();
                    } catch (InterruptedException e) {
                        // Ends the holder.
                    }
                    lock.unlock();
                });
                holder.setDaemon(true);
                holder.start();
                held.acquire();
            }
            var result = other.submit(() -> {
                ForkJoinTask.adapt(() -> {
                    gate.countDown();
                    future.complete(1);
                    queue.add(1);
                    permits.release();
                    release.countDown();
                    if (kind.equals("condition")) {
                        lock.lock();
                        signalled.signal();
                        lock.unlock();
                    }
                }).fork();
                switch (kind) {
                    case "latch" -> gate.await();
                    case "semaphore" -> permits.acquire();
                    case "lock" -> {
                        lock.lock();
                        lock.unlock();
                    }
                    case "cf.join" -> future.join();
                    case "queue.take" -> queue.take();
                    case "future.get" -> future.get();
                    default -> {
                        lock.lock();
                        signalled.await();
                        lock.unlock();
                    }
                }
                return "ran on " + other.getPoolSize() + " threads";
            });
            try {
                System.out.println(kind + " " + result.get(500, TimeUnit.MILLISECONDS));
            } catch (TimeoutException e) {
                System.out.println(kind + " stuck");
            }
            other.shutdownNow();
        }

        System.out.println("join at the limit " + limited(false, () -> {
            var task = ForkJoinTask.adapt(() -> 7);
            task.fork();
            task.join();
        }));
        System.out.println("managedBlock at the limit " + limited(false, () -> block()));
        System.out.println("managedBlock when saturated " + limited(true, () -> block()));

        var two = new ForkJoinPool(2);
        var first = new CountDownLatch(1);
        var second = new CountDownLatch(1);
        var x = two.submit(() -> {
            first.countDown();
            second.await();
            return "x";
        });
        var y = two.submit(() -> {
            second.countDown();
            first.await();
            return "y";
        });
        System.out.println("meet " + x.get() + y.get());
        two.close();
        pool.close();
    }

    static void block() {
        try {
            ForkJoinPool.managedBlock(never());
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }
}
