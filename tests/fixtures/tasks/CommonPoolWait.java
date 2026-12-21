import java.util.Date;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Common-pool behavior when every worker waits. The mode is the first argument:
 * - {@code signal}: the issue #434 program;
 * - {@code runs}: every untimed wait that lets another common-pool task run;
 * - {@code stays}: every wait that does not let another common-pool task run;
 * - {@code balance}: checks that the running-worker count stays exact across interruptions,
 *   a throwable leaving a task, repeated and nested waits, and waits outside pool workers;
 * - {@code deadlock}: every pool worker waits on a condition with no task queued (native only);
 * - {@code shutdown}: a shutdown hook signals waiting workers and checks a new task runs.
 */
public class CommonPoolWait {
    interface Wait {
        void run() throws Exception;
    }

    static int parallelism() {
        return Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
    }

    static void awaitAll(CountDownLatch latch) throws InterruptedException {
        if (!latch.await(5, TimeUnit.SECONDS)) {
            throw new AssertionError("workers did not start");
        }
    }

    static void checkRuns(String kind, Wait wait, Runnable release) throws Exception {
        int p = parallelism();
        CountDownLatch started = new CountDownLatch(p);
        CompletableFuture<?>[] workers = new CompletableFuture<?>[p];
        for (int i = 0; i < p; i++) {
            workers[i] = CompletableFuture.runAsync(() -> {
                started.countDown();
                try {
                    wait.run();
                } catch (Exception e) {
                    throw new AssertionError(kind, e);
                }
            });
        }
        awaitAll(started);
        CompletableFuture<Void> next = CompletableFuture.runAsync(release);
        next.get(5, TimeUnit.SECONDS);
        for (CompletableFuture<?> w : workers) {
            w.get(5, TimeUnit.SECONDS);
        }
        System.out.println(kind + ": ran");
    }

    static void checkStays(String kind, Wait wait, Runnable release) throws Exception {
        int p = parallelism();
        CountDownLatch started = new CountDownLatch(p);
        AtomicReferenceArray<Thread> threads = new AtomicReferenceArray<>(p);
        CompletableFuture<?>[] workers = new CompletableFuture<?>[p];
        for (int i = 0; i < p; i++) {
            int id = i;
            workers[i] = CompletableFuture.runAsync(() -> {
                threads.set(id, Thread.currentThread());
                started.countDown();
                try {
                    wait.run();
                } catch (InterruptedException e) {
                    // Released after timeout.
                } catch (Exception e) {
                    throw new AssertionError(kind, e);
                }
            });
        }
        awaitAll(started);
        // Let each started worker enter the blocking call.
        Thread.sleep(60);
        CompletableFuture<Void> next = CompletableFuture.runAsync(() -> {});
        boolean ran;
        try {
            next.get(150, TimeUnit.MILLISECONDS);
            ran = true;
        } catch (TimeoutException expected) {
            ran = false;
        }
        if (release != null) {
            release.run();
        } else {
            for (int i = 0; i < p; i++) {
                Thread t = threads.get(i);
                if (t != null) t.interrupt();
            }
        }
        next.get(5, TimeUnit.SECONDS);
        for (CompletableFuture<?> w : workers) {
            w.get(5, TimeUnit.SECONDS);
        }
        System.out.println(kind + ": " + (ran ? "ran" : "did not run"));
    }

    static void checkParallelism(String label) throws Exception {
        int p = parallelism();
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
        System.out.println(label + ": all=" + allStarted + " extraWhileBusy=" + extraRan
                + " exact=" + (atCheck == p));
    }

    static void runSignal() throws Exception {
        int p = parallelism();
        ReentrantLock lock = new ReentrantLock();
        Condition condition = lock.newCondition();
        boolean[] go = {false};
        CompletableFuture<?>[] workers = new CompletableFuture<?>[p + 1];
        for (int i = 0; i < p + 1; i++) {
            workers[i] = CompletableFuture.runAsync(() -> {
                lock.lock();
                try {
                    while (!go[0]) {
                        condition.awaitUninterruptibly();
                    }
                } finally {
                    lock.unlock();
                }
            });
        }
        CompletableFuture<Void> signal = CompletableFuture.runAsync(() -> {
            lock.lock();
            try {
                go[0] = true;
                condition.signalAll();
            } finally {
                lock.unlock();
            }
        });
        try {
            signal.get(5, TimeUnit.SECONDS);
            System.out.println("the signalling task ran");
        } catch (TimeoutException e) {
            System.out.println("the signalling task did not run");
        }
        for (CompletableFuture<?> w : workers) {
            w.get(5, TimeUnit.SECONDS);
        }
    }

    static void runAll() throws Exception {
        int p = parallelism();

        // ReentrantLock Condition
        {
            ReentrantLock lock = new ReentrantLock();
            Condition cond = lock.newCondition();
            boolean[] go = {false};
            checkRuns("condAwait", () -> {
                lock.lock();
                try {
                    while (!go[0]) cond.await();
                } finally {
                    lock.unlock();
                }
            }, () -> {
                lock.lock();
                try {
                    go[0] = true;
                    cond.signalAll();
                } finally {
                    lock.unlock();
                }
            });
        }
        {
            ReentrantLock lock = new ReentrantLock();
            Condition cond = lock.newCondition();
            boolean[] go = {false};
            checkRuns("condAwaitUninterruptibly", () -> {
                lock.lock();
                try {
                    while (!go[0]) cond.awaitUninterruptibly();
                } finally {
                    lock.unlock();
                }
            }, () -> {
                lock.lock();
                try {
                    go[0] = true;
                    cond.signalAll();
                } finally {
                    lock.unlock();
                }
            });
        }

        // ReentrantReadWriteLock write condition
        {
            ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
            Condition cond = rw.writeLock().newCondition();
            boolean[] go = {false};
            checkRuns("rwCondAwait", () -> {
                rw.writeLock().lock();
                try {
                    while (!go[0]) cond.await();
                } finally {
                    rw.writeLock().unlock();
                }
            }, () -> {
                rw.writeLock().lock();
                try {
                    go[0] = true;
                    cond.signalAll();
                } finally {
                    rw.writeLock().unlock();
                }
            });
        }
        {
            ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
            Condition cond = rw.writeLock().newCondition();
            boolean[] go = {false};
            checkRuns("rwCondAwaitUninterruptibly", () -> {
                rw.writeLock().lock();
                try {
                    while (!go[0]) cond.awaitUninterruptibly();
                } finally {
                    rw.writeLock().unlock();
                }
            }, () -> {
                rw.writeLock().lock();
                try {
                    go[0] = true;
                    cond.signalAll();
                } finally {
                    rw.writeLock().unlock();
                }
            });
        }

        // LinkedBlockingQueue
        {
            LinkedBlockingQueue<Integer> q = new LinkedBlockingQueue<>();
            checkRuns("lbqTake", q::take, () -> {
                for (int i = 0; i < p; i++) q.add(i);
            });
        }
        {
            LinkedBlockingQueue<Integer> q = new LinkedBlockingQueue<>(1);
            q.put(0);
            checkRuns("lbqPut", () -> q.put(1), () -> {
                for (int i = 0; i < p + 1; i++) {
                    try {
                        q.take();
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                }
            });
        }

        // ArrayBlockingQueue
        {
            ArrayBlockingQueue<Integer> q = new ArrayBlockingQueue<>(p);
            checkRuns("abqTake", q::take, () -> {
                for (int i = 0; i < p; i++) q.add(i);
            });
        }
        {
            ArrayBlockingQueue<Integer> q = new ArrayBlockingQueue<>(1);
            q.put(0);
            checkRuns("abqPut", () -> q.put(1), () -> {
                for (int i = 0; i < p + 1; i++) {
                    try {
                        q.take();
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                }
            });
        }

        // LinkedBlockingDeque
        {
            LinkedBlockingDeque<Integer> d = new LinkedBlockingDeque<>();
            checkRuns("lbdTake", d::take, () -> {
                for (int i = 0; i < p; i++) d.add(i);
            });
        }
        {
            LinkedBlockingDeque<Integer> d = new LinkedBlockingDeque<>();
            checkRuns("lbdTakeFirst", d::takeFirst, () -> {
                for (int i = 0; i < p; i++) d.add(i);
            });
        }
        {
            LinkedBlockingDeque<Integer> d = new LinkedBlockingDeque<>();
            checkRuns("lbdTakeLast", d::takeLast, () -> {
                for (int i = 0; i < p; i++) d.add(i);
            });
        }
        {
            LinkedBlockingDeque<Integer> d = new LinkedBlockingDeque<>(1);
            d.put(0);
            checkRuns("lbdPut", () -> d.put(1), () -> {
                for (int i = 0; i < p + 1; i++) {
                    try {
                        d.take();
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                }
            });
        }
        {
            LinkedBlockingDeque<Integer> d = new LinkedBlockingDeque<>(1);
            d.put(0);
            checkRuns("lbdPutFirst", () -> d.putFirst(1), () -> {
                for (int i = 0; i < p + 1; i++) {
                    try {
                        d.take();
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                }
            });
        }
        {
            LinkedBlockingDeque<Integer> d = new LinkedBlockingDeque<>(1);
            d.put(0);
            checkRuns("lbdPutLast", () -> d.putLast(1), () -> {
                for (int i = 0; i < p + 1; i++) {
                    try {
                        d.take();
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                }
            });
        }

        // SynchronousQueue (nonfair and fair)
        for (boolean fair : new boolean[] {false, true}) {
            String tag = fair ? "sqFair" : "sq";
            {
                SynchronousQueue<Integer> q = new SynchronousQueue<>(fair);
                checkRuns(tag + "Take", q::take, () -> {
                    for (int i = 0; i < p; i++) {
                        try {
                            q.put(i);
                        } catch (InterruptedException e) {
                            throw new AssertionError(e);
                        }
                    }
                });
            }
            {
                SynchronousQueue<Integer> q = new SynchronousQueue<>(fair);
                checkRuns(tag + "Put", () -> q.put(1), () -> {
                    for (int i = 0; i < p; i++) {
                        try {
                            q.take();
                        } catch (InterruptedException e) {
                            throw new AssertionError(e);
                        }
                    }
                });
            }
        }

        // CompletableFuture waits
        {
            CompletableFuture<String> f = new CompletableFuture<>();
            checkRuns("cfGet", f::get, () -> f.complete("ok"));
        }
        {
            CompletableFuture<String> f = new CompletableFuture<>();
            checkRuns("cfJoin", f::join, () -> f.complete("ok"));
        }
        {
            CompletableFuture<String> f = new CompletableFuture<>();
            checkRuns("cfGetTimed", () -> f.get(30, TimeUnit.SECONDS), () -> f.complete("ok"));
        }
    }

    static void runStays() throws Exception {
        // Timed Condition waits
        {
            ReentrantLock lock = new ReentrantLock();
            Condition cond = lock.newCondition();
            boolean[] go = {false};
            checkStays("condAwaitNanos", () -> {
                lock.lock();
                try {
                    if (!go[0]) cond.awaitNanos(TimeUnit.SECONDS.toNanos(10));
                } finally {
                    lock.unlock();
                }
            }, () -> {
                lock.lock();
                try {
                    go[0] = true;
                    cond.signalAll();
                } finally {
                    lock.unlock();
                }
            });
        }
        {
            ReentrantLock lock = new ReentrantLock();
            Condition cond = lock.newCondition();
            boolean[] go = {false};
            checkStays("condAwaitTimed", () -> {
                lock.lock();
                try {
                    if (!go[0]) cond.await(10, TimeUnit.SECONDS);
                } finally {
                    lock.unlock();
                }
            }, () -> {
                lock.lock();
                try {
                    go[0] = true;
                    cond.signalAll();
                } finally {
                    lock.unlock();
                }
            });
        }
        {
            ReentrantLock lock = new ReentrantLock();
            Condition cond = lock.newCondition();
            boolean[] go = {false};
            checkStays("condAwaitUntil", () -> {
                lock.lock();
                try {
                    if (!go[0]) cond.awaitUntil(new Date(System.currentTimeMillis() + 10_000));
                } finally {
                    lock.unlock();
                }
            }, () -> {
                lock.lock();
                try {
                    go[0] = true;
                    cond.signalAll();
                } finally {
                    lock.unlock();
                }
            });
        }
        {
            ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
            Condition cond = rw.writeLock().newCondition();
            boolean[] go = {false};
            checkStays("rwCondAwaitNanos", () -> {
                rw.writeLock().lock();
                try {
                    if (!go[0]) cond.awaitNanos(TimeUnit.SECONDS.toNanos(10));
                } finally {
                    rw.writeLock().unlock();
                }
            }, () -> {
                rw.writeLock().lock();
                try {
                    go[0] = true;
                    cond.signalAll();
                } finally {
                    rw.writeLock().unlock();
                }
            });
        }

        int p = parallelism();
        // Timed blocking queue waits (interrupted after the timeout check).
        {
            LinkedBlockingQueue<Integer> q = new LinkedBlockingQueue<>();
            checkStays("lbqPollTimed", () -> q.poll(10, TimeUnit.SECONDS), null);
        }
        {
            LinkedBlockingQueue<Integer> q = new LinkedBlockingQueue<>(1);
            q.put(0);
            checkStays("lbqOfferTimed", () -> q.offer(1, 10, TimeUnit.SECONDS), null);
        }
        {
            ArrayBlockingQueue<Integer> q = new ArrayBlockingQueue<>(p);
            checkStays("abqPollTimed", () -> q.poll(10, TimeUnit.SECONDS), null);
        }
        {
            ArrayBlockingQueue<Integer> q = new ArrayBlockingQueue<>(1);
            q.put(0);
            checkStays("abqOfferTimed", () -> q.offer(1, 10, TimeUnit.SECONDS), null);
        }
        {
            LinkedBlockingDeque<Integer> d = new LinkedBlockingDeque<>();
            checkStays("lbdPollTimed", () -> d.poll(10, TimeUnit.SECONDS), null);
        }
        {
            LinkedBlockingDeque<Integer> d = new LinkedBlockingDeque<>();
            checkStays("lbdPollFirstTimed", () -> d.pollFirst(10, TimeUnit.SECONDS), null);
        }
        {
            LinkedBlockingDeque<Integer> d = new LinkedBlockingDeque<>();
            checkStays("lbdPollLastTimed", () -> d.pollLast(10, TimeUnit.SECONDS), null);
        }
        {
            LinkedBlockingDeque<Integer> d = new LinkedBlockingDeque<>(1);
            d.put(0);
            checkStays("lbdOfferTimed", () -> d.offer(1, 10, TimeUnit.SECONDS), null);
        }
        {
            LinkedBlockingDeque<Integer> d = new LinkedBlockingDeque<>(1);
            d.put(0);
            checkStays("lbdOfferFirstTimed", () -> d.offerFirst(1, 10, TimeUnit.SECONDS), null);
        }
        {
            LinkedBlockingDeque<Integer> d = new LinkedBlockingDeque<>(1);
            d.put(0);
            checkStays("lbdOfferLastTimed", () -> d.offerLast(1, 10, TimeUnit.SECONDS), null);
        }
        {
            SynchronousQueue<Integer> q = new SynchronousQueue<>();
            checkStays("sqPollTimed", () -> q.poll(10, TimeUnit.SECONDS), null);
        }
        {
            SynchronousQueue<Integer> q = new SynchronousQueue<>();
            checkStays("sqOfferTimed", () -> q.offer(1, 10, TimeUnit.SECONDS), null);
        }

        // Locks, Semaphore, CountDownLatch, monitor, sleep, park, join
        {
            ReentrantLock held = new ReentrantLock();
            held.lock();
            checkStays("lock", () -> { held.lock(); held.unlock(); }, held::unlock);
        }
        {
            ReentrantLock held = new ReentrantLock();
            held.lock();
            checkStays("lockInterruptibly", () -> { held.lockInterruptibly(); held.unlock(); }, held::unlock);
        }
        {
            ReentrantLock held = new ReentrantLock();
            held.lock();
            checkStays("tryLockTimed", () -> {
                if (held.tryLock(10, TimeUnit.SECONDS)) held.unlock();
            }, held::unlock);
        }
        {
            ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
            rw.writeLock().lock();
            checkStays("readLock", () -> {
                rw.readLock().lock();
                rw.readLock().unlock();
            }, () -> rw.writeLock().unlock());
        }
        {
            Semaphore sem = new Semaphore(0);
            checkStays("semaphore", sem::acquire, () -> sem.release(p));
        }
        {
            Semaphore sem = new Semaphore(0);
            checkStays("semaphoreTimed", () -> sem.tryAcquire(10, TimeUnit.SECONDS), () -> sem.release(p));
        }
        {
            CountDownLatch latch = new CountDownLatch(1);
            checkStays("latch", latch::await, latch::countDown);
        }
        {
            CountDownLatch latch = new CountDownLatch(1);
            checkStays("latchTimed", () -> latch.await(10, TimeUnit.SECONDS), latch::countDown);
        }
        {
            Object mon = new Object();
            boolean[] go = {false};
            checkStays("wait", () -> {
                synchronized (mon) {
                    while (!go[0]) mon.wait();
                }
            }, () -> {
                synchronized (mon) {
                    go[0] = true;
                    mon.notifyAll();
                }
            });
        }
        {
            Object mon = new Object();
            CompletableFuture<?>[] workers = new CompletableFuture<?>[p];
            CompletableFuture<Void> next;
            boolean ran;
            synchronized (mon) {
                CountDownLatch started = new CountDownLatch(p);
                for (int i = 0; i < p; i++) {
                    workers[i] = CompletableFuture.runAsync(() -> {
                        started.countDown();
                        synchronized (mon) {
                        }
                    });
                }
                awaitAll(started);
                Thread.sleep(60);
                next = CompletableFuture.runAsync(() -> {});
                try {
                    next.get(150, TimeUnit.MILLISECONDS);
                    ran = true;
                } catch (TimeoutException expected) {
                    ran = false;
                }
            }
            next.get(5, TimeUnit.SECONDS);
            for (CompletableFuture<?> w : workers) {
                w.get(5, TimeUnit.SECONDS);
            }
            System.out.println("synchronized: " + (ran ? "ran" : "did not run"));
        }
        {
            AtomicReferenceArray<Thread> threads = new AtomicReferenceArray<>(p);
            AtomicInteger idx = new AtomicInteger();
            checkStays("sleep", () -> {
                threads.set(idx.getAndIncrement(), Thread.currentThread());
                Thread.sleep(10_000);
            }, () -> {
                for (int i = 0; i < p; i++) {
                    Thread t = threads.get(i);
                    if (t != null) t.interrupt();
                }
            });
        }
        {
            AtomicBoolean stop = new AtomicBoolean();
            AtomicReferenceArray<Thread> threads = new AtomicReferenceArray<>(p);
            AtomicInteger idx = new AtomicInteger();
            checkStays("park", () -> {
                threads.set(idx.getAndIncrement(), Thread.currentThread());
                while (!stop.get()) LockSupport.park();
            }, () -> {
                stop.set(true);
                for (int i = 0; i < p; i++) {
                    Thread t = threads.get(i);
                    if (t != null) LockSupport.unpark(t);
                }
            });
        }
        {
            Thread sleeper = new Thread(() -> {
                try {
                    Thread.sleep(10_000);
                } catch (InterruptedException ignored) {
                }
            });
            sleeper.setDaemon(true);
            sleeper.start();
            checkStays("join", sleeper::join, sleeper::interrupt);
            sleeper.join(5_000);
        }
    }

    static void runBalance() throws Exception {
        int p = parallelism();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {});

        // Repeated interruptions on Condition and BlockingQueue waits.
        ReentrantLock lock = new ReentrantLock();
        Condition cond = lock.newCondition();
        LinkedBlockingQueue<Integer> q = new LinkedBlockingQueue<>();
        ArrayBlockingQueue<Integer> full = new ArrayBlockingQueue<>(1);
        full.put(1);
        for (int round = 0; round < 5; round++) {
            CountDownLatch entered = new CountDownLatch(p);
            AtomicReferenceArray<Thread> waiting = new AtomicReferenceArray<>(p);
            CompletableFuture<?>[] workers = new CompletableFuture<?>[p];
            for (int i = 0; i < p; i++) {
                int id = i;
                int kind = (round + i) % 3;
                workers[i] = CompletableFuture.runAsync(() -> {
                    waiting.set(id, Thread.currentThread());
                    entered.countDown();
                    try {
                        if (kind == 0) {
                            lock.lock();
                            try {
                                cond.await();
                            } finally {
                                lock.unlock();
                            }
                        } else if (kind == 1) {
                            q.take();
                        } else {
                            full.put(2);
                        }
                    } catch (InterruptedException expected) {
                    }
                });
            }
            awaitAll(entered);
            Thread.sleep(40);
            for (int i = 0; i < p; i++) {
                waiting.get(i).interrupt();
            }
            for (CompletableFuture<?> w : workers) {
                w.get(5, TimeUnit.SECONDS);
            }
        }
        checkParallelism("afterInterrupts");

        // Throwable escaping a pool worker directly (bypassing CompletableFuture.submit catch).
        Executor common = new CompletableFuture<>().defaultExecutor();
        CountDownLatch thrownDone = new CountDownLatch(p);
        for (int i = 0; i < p; i++) {
            boolean[] go = {false};
            ReentrantLock tLock = new ReentrantLock();
            Condition tCond = tLock.newCondition();
            CountDownLatch entered = new CountDownLatch(1);
            common.execute(() -> {
                try {
                    tLock.lock();
                    try {
                        entered.countDown();
                        while (!go[0]) {
                            tCond.await();
                        }
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    } finally {
                        tLock.unlock();
                    }
                    throw new RuntimeException("boom");
                } finally {
                    thrownDone.countDown();
                }
            });
            awaitAll(entered);
            CompletableFuture.runAsync(() -> {
                tLock.lock();
                try {
                    go[0] = true;
                    tCond.signalAll();
                } finally {
                    tLock.unlock();
                }
            }).get(5, TimeUnit.SECONDS);
        }
        awaitAll(thrownDone);
        Thread.sleep(60);
        checkParallelism("afterThrowable");

        // Repeated waits in a loop and nested waits across three pool tasks.
        for (int round = 0; round < 3; round++) {
            ReentrantLock nLock = new ReentrantLock();
            Condition nCond = nLock.newCondition();
            boolean[] nGo = {false};
            LinkedBlockingQueue<Integer> nQueue = new LinkedBlockingQueue<>();
            CompletableFuture<Void> a = CompletableFuture.runAsync(() -> {
                nLock.lock();
                try {
                    while (!nGo[0]) nCond.awaitUninterruptibly();
                } finally {
                    nLock.unlock();
                }
            });
            CompletableFuture<Void> b = CompletableFuture.runAsync(() -> {
                try {
                    nQueue.take();
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
                nLock.lock();
                try {
                    nGo[0] = true;
                    nCond.signalAll();
                } finally {
                    nLock.unlock();
                }
            });
            CompletableFuture<Void> c = CompletableFuture.runAsync(() -> nQueue.add(1));
            c.get(5, TimeUnit.SECONDS);
            b.get(5, TimeUnit.SECONDS);
            a.get(5, TimeUnit.SECONDS);
        }
        checkParallelism("afterNested");

        // Waits outside pool workers must not touch CommonPool's count.
        CountDownLatch entered = new CountDownLatch(p);
        CountDownLatch releasePool = new CountDownLatch(1);
        CompletableFuture<?>[] busy = new CompletableFuture<?>[p];
        for (int i = 0; i < p; i++) {
            busy[i] = CompletableFuture.runAsync(() -> {
                entered.countDown();
                try {
                    releasePool.await();
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            });
        }
        awaitAll(entered);

        // Plain thread waiting on Condition and BlockingQueue.
        ReentrantLock extLock = new ReentrantLock();
        Condition extCond = extLock.newCondition();
        boolean[] extGo = {false};
        LinkedBlockingQueue<Integer> extQ = new LinkedBlockingQueue<>();
        CountDownLatch plainWaiting = new CountDownLatch(1);
        Thread plain = new Thread(() -> {
            plainWaiting.countDown();
            extLock.lock();
            try {
                while (!extGo[0]) extCond.awaitUninterruptibly();
            } finally {
                extLock.unlock();
            }
            try {
                extQ.take();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
        plain.start();
        awaitAll(plainWaiting);

        // Worker of another executor waiting on Condition and BlockingQueue.
        ExecutorService other = Executors.newSingleThreadExecutor();
        CountDownLatch execWaiting = new CountDownLatch(1);
        var execFuture = other.submit(() -> {
            execWaiting.countDown();
            extLock.lock();
            try {
                while (!extGo[0]) extCond.awaitUninterruptibly();
            } finally {
                extLock.unlock();
            }
            try {
                extQ.take();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        });
        awaitAll(execWaiting);

        // main waiting on Condition while plain/exec threads also wait and pool is full.
        Thread mainWaker = new Thread(() -> {
            try {
                Thread.sleep(60);
            } catch (InterruptedException ignored) {
            }
            extLock.lock();
            try {
                extGo[0] = true;
                extCond.signalAll();
            } finally {
                extLock.unlock();
            }
            extQ.add(1);
            extQ.add(2);
        });
        mainWaker.start();
        extLock.lock();
        try {
            while (!extGo[0]) extCond.awaitUninterruptibly();
        } finally {
            extLock.unlock();
        }
        CompletableFuture<Void> blocked = CompletableFuture.runAsync(() -> {});
        boolean extraRan;
        try {
            blocked.get(150, TimeUnit.MILLISECONDS);
            extraRan = true;
        } catch (TimeoutException expected) {
            extraRan = false;
        }
        releasePool.countDown();
        blocked.get(5, TimeUnit.SECONDS);
        for (CompletableFuture<?> w : busy) {
            w.get(5, TimeUnit.SECONDS);
        }
        plain.join(5_000);
        execFuture.get(5, TimeUnit.SECONDS);
        mainWaker.join(5_000);
        other.shutdown();
        System.out.println("externalWaiters: extraWhileBusy=" + extraRan);
        checkParallelism("afterExternal");
    }

    static void runDeadlock() throws Exception {
        ReentrantLock lock = new ReentrantLock();
        Condition cond = lock.newCondition();
        CountDownLatch entered = new CountDownLatch(1);
        CompletableFuture.runAsync(() -> {
            lock.lock();
            try {
                entered.countDown();
                cond.awaitUninterruptibly();
            } finally {
                lock.unlock();
            }
        });
        awaitAll(entered);
        lock.lock();
        try {
            cond.awaitUninterruptibly();
        } finally {
            lock.unlock();
        }
    }

    static void runShutdown() throws Exception {
        int p = parallelism();
        ReentrantLock lock = new ReentrantLock();
        Condition cond = lock.newCondition();
        boolean[] go = {false};
        CountDownLatch entered = new CountDownLatch(p);
        for (int i = 0; i < p; i++) {
            CompletableFuture.runAsync(() -> {
                entered.countDown();
                lock.lock();
                try {
                    while (!go[0]) {
                        cond.awaitUninterruptibly();
                    }
                } finally {
                    lock.unlock();
                }
            });
        }
        awaitAll(entered);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                CompletableFuture<Void> waker = CompletableFuture.runAsync(() -> {
                    lock.lock();
                    try {
                        go[0] = true;
                        cond.signalAll();
                    } finally {
                        lock.unlock();
                    }
                });
                waker.get(5, TimeUnit.SECONDS);
                System.out.println("shutdown signalled");
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }));
        System.exit(0);
    }

    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "signal" -> runSignal();
            case "runs" -> runAll();
            case "stays" -> runStays();
            case "balance" -> runBalance();
            case "deadlock" -> runDeadlock();
            case "shutdown" -> runShutdown();
            default -> throw new IllegalArgumentException(args[0]);
        }
    }
}
