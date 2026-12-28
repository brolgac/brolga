import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Triggers {@code OutOfMemoryError} inside {@code PoolEngine.parking()}, as it starts a thread,
 * under an address space limit, then checks that the running-worker count is still exact.
 */
public class CommonPoolStartFail {
    static int parallelism() {
        return Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
    }

    public static void main(String[] args) throws Exception {
        int p = parallelism();
        Executor common = new CompletableFuture<>().defaultExecutor();
        AtomicReference<Throwable> caught = new AtomicReference<>();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> caught.set(e));

        ReentrantLock lock = new ReentrantLock();
        Condition cond = lock.newCondition();
        CountDownLatch workerReady = new CountDownLatch(p);
        // Worker 0 waits for this asleep, which is no wait another worker stands in for: it
        // stays the one unblocked worker, so no spare is made before it blocks.
        AtomicBoolean waitNow = new AtomicBoolean();
        // The others wait on a condition, which another worker may stand in for.
        ReentrantLock othersLock = new ReentrantLock();
        Condition releaseOthers = othersLock.newCondition();
        AtomicBoolean released = new AtomicBoolean();
        AtomicReference<Thread> worker0 = new AtomicReference<>();
        CountDownLatch[] othersDone = new CountDownLatch[Math.max(0, p - 1)];
        for (int i = 0; i < othersDone.length; i++) {
            othersDone[i] = new CountDownLatch(1);
        }

        // Start p workers and hold them with CountDownLatch so none releases its slot early.
        for (int i = 0; i < p; i++) {
            int id = i;
            common.execute(() -> {
                if (id == 0) {
                    worker0.set(Thread.currentThread());
                }
                workerReady.countDown();
                try {
                    if (id == 0) {
                        while (!waitNow.get()) {
                            Thread.sleep(1);
                        }
                        lock.lock();
                        try {
                            cond.await();
                        } finally {
                            lock.unlock();
                        }
                    } else {
                        othersLock.lock();
                        try {
                            while (!released.get()) {
                                releaseOthers.await();
                            }
                        } finally {
                            othersLock.unlock();
                        }
                    }
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                } finally {
                    if (id > 0) {
                        othersDone[id - 1].countDown();
                    }
                }
            });
        }
        if (!workerReady.await(5, TimeUnit.SECONDS)) {
            throw new AssertionError("pool workers did not start");
        }

        // Queue one more task, which the replacement of worker 0 would run.
        common.execute(() -> {});

        // Exhaust stack address space with parked platform threads.
        ArrayList<Thread> fillers = new ArrayList<>();
        boolean[] stop = {false};
        boolean refused = false;
        while (fillers.size() < 100_000) {
            Thread t = new Thread(() -> {
                while (!stop[0]) {
                    LockSupport.park();
                }
            });
            try {
                t.start();
            } catch (OutOfMemoryError e) {
                refused = true;
                break;
            }
            fillers.add(t);
        }

        // Worker 0 enters cond.await() while address space is exhausted.
        waitNow.set(true);
        worker0.get().join(5_000);

        // Release remaining pool workers and filler threads so the pool can start workers again.
        othersLock.lock();
        released.set(true);
        releaseOthers.signalAll();
        othersLock.unlock();
        stop[0] = true;
        for (Thread t : fillers) {
            LockSupport.unpark(t);
        }
        for (Thread t : fillers) {
            t.join();
        }
        for (CountDownLatch done : othersDone) {
            done.await(5, TimeUnit.SECONDS);
        }

        // Drain the queued task if no worker remained to pick it up.
        CompletableFuture.runAsync(() -> {}).get(5, TimeUnit.SECONDS);

        // Check that all p (and at most p) latch-blocked tasks start simultaneously.
        CountDownLatch entered = new CountDownLatch(p);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger started = new AtomicInteger();
        CompletableFuture<?>[] tasks = new CompletableFuture<?>[p + 1];
        for (int i = 0; i < p; i++) {
            tasks[i] = CompletableFuture.runAsync(() -> {
                started.incrementAndGet();
                entered.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            });
        }
        boolean allStarted = entered.await(5, TimeUnit.SECONDS);
        tasks[p] = CompletableFuture.runAsync(() -> {});
        boolean extraRan;
        try {
            tasks[p].get(150, TimeUnit.MILLISECONDS);
            extraRan = true;
        } catch (TimeoutException expected) {
            extraRan = false;
        }
        int atCheck = started.get();
        release.countDown();
        for (CompletableFuture<?> t : tasks) {
            t.get(5, TimeUnit.SECONDS);
        }
        System.out.println("refused: " + refused);
        System.out.println("parkingOom: " + (caught.get() instanceof OutOfMemoryError));
        System.out.println("all=" + allStarted + " extraWhileBusy=" + extraRan
                + " exact=" + (atCheck == p));
    }
}
