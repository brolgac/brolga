import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/** Expired waits still release, restore and leave their queues in a threaded program. */
public class LocksTimedFar {
    static final long LIMIT_MILLIS = 20_000;

    interface Case {
        void run() throws Exception;
    }

    static void check(boolean holds, String detail) {
        if (!holds) {
            throw new AssertionError(detail);
        }
    }

    static void run(String name, Case body) throws InterruptedException {
        final String[] result = {"no result"};
        Thread worker = Thread.ofVirtual().start(() -> {
            try {
                body.run();
                result[0] = "ok";
            } catch (Throwable e) {
                result[0] = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
        });
        worker.join(LIMIT_MILLIS);
        if (worker.isAlive()) {
            System.out.println(name + ": still waiting");
            worker.interrupt();
            worker.join(LIMIT_MILLIS);
            check(!worker.isAlive(), name + " cleanup still waiting");
        } else {
            System.out.println(name + ": " + result[0]);
        }
    }

    static void untilQueued(ReentrantLock lock, Thread peer) {
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(LIMIT_MILLIS);
        while (!lock.hasQueuedThread(peer)) {
            check(peer.isAlive() && System.nanoTime() < end, "peer did not queue");
            Thread.yield();
        }
    }

    static void condition(String name, boolean nanos, long duration, boolean fair) throws InterruptedException {
        ReentrantLock lock = new ReentrantLock(fair);
        Condition condition = lock.newCondition();
        run(name, () -> {
            lock.lock();
            lock.lock();
            try {
                if (nanos) {
                    long left = condition.awaitNanos(duration);
                    check(left <= 0, "positive remainder");
                    if (duration == Long.MIN_VALUE || duration <= -1_000_000_000L) {
                        check(left == Long.MIN_VALUE, "MIN remainder");
                    }
                } else {
                    check(!condition.await(duration, TimeUnit.NANOSECONDS), "signalled");
                }
                check(lock.getHoldCount() == 2, "holds not restored");
                check(!lock.hasWaiters(condition), "expired waiter remains");
            } finally {
                lock.unlock();
                lock.unlock();
            }
            final boolean[] signalled = {false};
            Thread next = Thread.ofVirtual().start(() -> {
                lock.lock();
                try {
                    signalled[0] = condition.await(LIMIT_MILLIS, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                } finally {
                    lock.unlock();
                }
            });
            long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(LIMIT_MILLIS);
            while (true) {
                lock.lock();
                boolean waiting = lock.hasWaiters(condition);
                if (waiting) {
                    condition.signal();
                }
                lock.unlock();
                if (waiting) {
                    break;
                }
                check(next.isAlive() && System.nanoTime() < end, "next waiter did not enroll");
                Thread.yield();
            }
            next.join(LIMIT_MILLIS);
            if (next.isAlive()) {
                next.interrupt();
                next.join(LIMIT_MILLIS);
            }
            check(!next.isAlive() && signalled[0], "later signal lost");
        });
    }

    static void heldLock(String name, long time, TimeUnit unit) throws InterruptedException {
        ReentrantLock lock = new ReentrantLock(true);
        lock.lock();
        try {
            run(name, () -> check(!lock.tryLock(time, unit), "took held lock"));
            check(!lock.hasQueuedThreads(), "failed attempt remains queued");
        } finally {
            lock.unlock();
        }
    }

    static void heldReadWrite(String name, boolean read) throws InterruptedException {
        ReentrantReadWriteLock lock = new ReentrantReadWriteLock(true);
        if (read) {
            lock.writeLock().lock();
        } else {
            lock.readLock().lock();
        }
        try {
            run(name, () -> {
                boolean took = read ? lock.readLock().tryLock(Long.MIN_VALUE, TimeUnit.NANOSECONDS)
                        : lock.writeLock().tryLock(Long.MIN_VALUE, TimeUnit.NANOSECONDS);
                check(!took, "took incompatible lock");
            });
            check(!lock.hasQueuedThreads(), "failed attempt remains queued");
        } finally {
            if (read) {
                lock.writeLock().unlock();
            } else {
                lock.readLock().unlock();
            }
        }
    }

    static void fairCondition(String name, long time) throws InterruptedException {
        ReentrantLock lock = new ReentrantLock(true);
        Condition condition = lock.newCondition();
        run(name, () -> {
            lock.lock();
            lock.lock();
            final boolean[] peerRan = {false};
            Thread peer = Thread.ofVirtual().start(() -> {
                lock.lock();
                try {
                    peerRan[0] = true;
                } finally {
                    lock.unlock();
                }
            });
            try {
                untilQueued(lock, peer);
                long left = condition.awaitNanos(time);
                check(left <= 0, "positive remainder");
                check(peerRan[0], "fair peer did not run first");
                check(lock.getHoldCount() == 2, "holds not restored");
                check(!lock.hasWaiters(condition), "expired waiter remains");
            } finally {
                lock.unlock();
                lock.unlock();
            }
            peer.join(LIMIT_MILLIS);
            check(!peer.isAlive(), "peer did not finish");
        });
    }

    static void freeAndInterrupted() throws InterruptedException {
        run("free tryLock MIN", () -> {
            ReentrantLock lock = new ReentrantLock(true);
            check(lock.tryLock(Long.MIN_VALUE, TimeUnit.NANOSECONDS), "free lock refused");
            lock.unlock();
        });
        run("interrupted tryLock MIN", () -> {
            ReentrantLock lock = new ReentrantLock(true);
            Thread.currentThread().interrupt();
            try {
                lock.tryLock(Long.MIN_VALUE, TimeUnit.NANOSECONDS);
                throw new AssertionError("did not throw");
            } catch (InterruptedException expected) {
                check(!Thread.currentThread().isInterrupted(), "interrupt not cleared");
                check(!lock.isHeldByCurrentThread(), "lock acquired");
            }
        });
        run("interrupted await MIN", () -> {
            ReentrantLock lock = new ReentrantLock();
            Condition condition = lock.newCondition();
            lock.lock();
            Thread.currentThread().interrupt();
            try {
                condition.awaitNanos(Long.MIN_VALUE);
                throw new AssertionError("did not throw");
            } catch (InterruptedException expected) {
                check(!Thread.currentThread().isInterrupted(), "interrupt not cleared");
                check(lock.getHoldCount() == 1, "hold changed");
            } finally {
                lock.unlock();
            }
        });
    }

    static void controls() throws InterruptedException {
        run("semaphore MIN", () -> check(!new Semaphore(0).tryAcquire(Long.MIN_VALUE, TimeUnit.NANOSECONDS), "acquired"));
        run("latch MIN", () -> check(!new CountDownLatch(1).await(Long.MIN_VALUE, TimeUnit.NANOSECONDS), "completed"));
        run("poll MIN", () -> check(new LinkedBlockingQueue<>().poll(Long.MIN_VALUE, TimeUnit.NANOSECONDS) == null, "polled"));
        run("offer MIN", () -> {
            LinkedBlockingQueue<Integer> queue = new LinkedBlockingQueue<>(1);
            queue.add(1);
            check(!queue.offer(2, Long.MIN_VALUE, TimeUnit.NANOSECONDS), "offered");
        });
        run("future MIN", () -> {
            try {
                new CompletableFuture<>().get(Long.MIN_VALUE, TimeUnit.NANOSECONDS);
                throw new AssertionError("completed");
            } catch (TimeoutException expected) {
                // The expired wait must throw.
            }
        });
        run("park MIN", () -> LockSupport.parkNanos(Long.MIN_VALUE));
    }

    public static void main(String[] args) throws Exception {
        condition("awaitNanos MIN", true, Long.MIN_VALUE, false);
        condition("await MIN", false, Long.MIN_VALUE, false);
        heldLock("tryLock MIN", Long.MIN_VALUE, TimeUnit.NANOSECONDS);
        heldLock("tryLock saturated DAYS", -Long.MAX_VALUE, TimeUnit.DAYS);
        heldReadWrite("read tryLock MIN", true);
        heldReadWrite("write tryLock MIN", false);
        fairCondition("fair awaitNanos MIN", Long.MIN_VALUE);
        fairCondition("fair awaitNanos zero", 0);
        freeAndInterrupted();
        controls();
    }
}
