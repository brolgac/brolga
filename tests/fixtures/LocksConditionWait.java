import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Threads that wait on a Condition: signal wakes the longest waiter, signalAll wakes every one, a
 * wait gives up every hold and takes the same count back, an interrupt during a wait throws only
 * once the lock is held again, and timed waits run out. A signal moves its waiter into the lock's
 * queue at once, ahead of threads that ask later, and the waiter returns as signalled though an
 * interrupt or its time comes after. Each step waits for the state it needs, so the output depends
 * only on what the API documentation specifies.
 */
public class LocksConditionWait {
    static int waiting(ReentrantLock lock, Condition c) {
        lock.lock();
        try {
            return lock.getWaitQueueLength(c);
        } finally {
            lock.unlock();
        }
    }

    static void untilWaiting(ReentrantLock lock, Condition c, int n) {
        while (waiting(lock, c) < n) {
            Thread.yield();
        }
    }

    static Thread start(String name, Runnable body) {
        return Thread.ofVirtual().name(name).start(body);
    }

    static void signalOne() throws InterruptedException {
        System.out.println("signal wakes the longest waiter");
        ReentrantLock lock = new ReentrantLock();
        Condition c = lock.newCondition();
        List<Thread> threads = new ArrayList<>();
        for (int i = 1; i <= 2; i++) {
            String name = "w" + i;
            threads.add(start(name, () -> {
                lock.lock();
                lock.lock();
                try {
                    c.awaitUninterruptibly();
                    System.out.println("  " + name + " woke, holds " + lock.getHoldCount());
                } finally {
                    lock.unlock();
                    lock.unlock();
                }
            }));
            untilWaiting(lock, c, i);
        }
        lock.lock();
        System.out.println("  has waiters " + lock.hasWaiters(c) + ", " + lock.getWaitQueueLength(c));
        c.signal();
        System.out.println("  after signal " + lock.getWaitQueueLength(c));
        lock.unlock();
        threads.get(0).join();
        lock.lock();
        System.out.println("  w2 still waits: " + lock.getWaitQueueLength(c));
        c.signal();
        lock.unlock();
        threads.get(1).join();
    }

    static void signalAll() throws InterruptedException {
        System.out.println("signalAll wakes every waiter");
        ReentrantLock lock = new ReentrantLock();
        Condition c = lock.newCondition();
        TreeSet<String> woke = new TreeSet<>();
        List<Thread> threads = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            String name = "w" + i;
            threads.add(start(name, () -> {
                lock.lock();
                try {
                    c.awaitUninterruptibly();
                    woke.add(name);
                } finally {
                    lock.unlock();
                }
            }));
            untilWaiting(lock, c, i);
        }
        lock.lock();
        c.signalAll();
        System.out.println("  waiting after signalAll " + lock.getWaitQueueLength(c));
        lock.unlock();
        for (Thread t : threads) {
            t.join();
        }
        System.out.println("  woke " + woke);
    }

    static void interrupted() throws InterruptedException {
        System.out.println("an interrupt during await");
        ReentrantLock lock = new ReentrantLock();
        Condition c = lock.newCondition();
        Thread w = start("w", () -> {
            lock.lock();
            try {
                c.await();
                System.out.println("  w returned");
            } catch (InterruptedException e) {
                System.out.println("  w interrupted, holds " + lock.isHeldByCurrentThread()
                        + ", status " + Thread.currentThread().isInterrupted());
            } finally {
                lock.unlock();
            }
        });
        untilWaiting(lock, c, 1);
        lock.lock();
        w.interrupt();
        while (!lock.hasQueuedThread(w) || w.getState() != Thread.State.WAITING) {
            Thread.yield();
        }
        System.out.println("  w is " + w.getState() + " while the lock is held, waiting " + lock.getWaitQueueLength(c));
        lock.unlock();
        w.join();
    }

    static void uninterruptible() throws InterruptedException {
        System.out.println("an interrupt during awaitUninterruptibly");
        ReentrantLock lock = new ReentrantLock();
        Condition c = lock.newCondition();
        Thread w = start("w", () -> {
            lock.lock();
            try {
                c.awaitUninterruptibly();
                System.out.println("  w returned, status " + Thread.currentThread().isInterrupted());
            } finally {
                lock.unlock();
            }
        });
        untilWaiting(lock, c, 1);
        w.interrupt();
        for (int i = 0; i < 20; i++) {
            Thread.yield();
        }
        System.out.println("  still waiting " + waiting(lock, c));
        lock.lock();
        c.signal();
        lock.unlock();
        w.join();
    }

    static void timed() throws InterruptedException {
        System.out.println("timed waits");
        ReentrantLock lock = new ReentrantLock();
        Condition c = lock.newCondition();
        lock.lock();
        long left = c.awaitNanos(TimeUnit.MILLISECONDS.toNanos(20));
        System.out.println("  awaitNanos ran out: " + (left <= 0) + ", holds " + lock.getHoldCount());
        System.out.println("  await(20ms) ran out: " + !c.await(20, TimeUnit.MILLISECONDS));
        lock.unlock();
        Thread w = start("w", () -> {
            lock.lock();
            try {
                System.out.println("  w signalled in time: " + c.await(1, TimeUnit.MINUTES));
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            } finally {
                lock.unlock();
            }
        });
        untilWaiting(lock, c, 1);
        lock.lock();
        c.signal();
        lock.unlock();
        w.join();
    }

    static void writeLockCondition() throws InterruptedException {
        System.out.println("a write lock's condition");
        ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
        Condition c = rw.writeLock().newCondition();
        Thread w = start("w", () -> {
            rw.writeLock().lock();
            try {
                c.awaitUninterruptibly();
                System.out.println("  w woke, write holds " + rw.getWriteHoldCount());
            } finally {
                rw.writeLock().unlock();
            }
        });
        while (true) {
            rw.writeLock().lock();
            int n = rw.getWaitQueueLength(c);
            if (n == 1) {
                System.out.println("  w waits with the write lock given up, so main holds it: " + rw.isWriteLockedByCurrentThread());
                c.signal();
                rw.writeLock().unlock();
                break;
            }
            rw.writeLock().unlock();
            Thread.yield();
        }
        w.join();
    }

    /** Takes the lock once the waiter waits on the condition, and keeps it. */
    static void lockOnceWaiting(ReentrantLock lock, Condition c) {
        while (true) {
            lock.lock();
            if (lock.getWaitQueueLength(c) == 1) {
                return;
            }
            lock.unlock();
            Thread.yield();
        }
    }

    /**
     * A signal moves the waiter into the lock's queue at once: the signalling thread, still holding
     * the lock, sees it queued and no longer waiting, and a thread that asks for the lock after
     * the signal goes after it.
     */
    static void signalQueuesTheWaiter(boolean fair) throws InterruptedException {
        System.out.println("signal queues the waiter for the lock, fair " + fair);
        ReentrantLock lock = new ReentrantLock(fair);
        Condition c = lock.newCondition();
        List<String> order = new ArrayList<>();
        Thread a = start("a", () -> {
            lock.lock();
            c.awaitUninterruptibly();
            order.add("a");
            lock.unlock();
        });
        lockOnceWaiting(lock, c);
        c.signal();
        System.out.println("  a queued " + lock.hasQueuedThread(a) + ", queue length " + lock.getQueueLength()
                + ", waiting " + lock.getWaitQueueLength(c));
        Thread b = start("b", () -> {
            lock.lock();
            order.add("b");
            lock.unlock();
        });
        while (!lock.hasQueuedThread(b)) {
            Thread.yield();
        }
        lock.unlock();
        a.join();
        b.join();
        System.out.println("  took it in order " + order);
    }

    static void writeConditionQueuesTheWaiter() throws InterruptedException {
        System.out.println("a write lock's signal queues the waiter for the lock");
        ReentrantReadWriteLock rw = new ReentrantReadWriteLock(true);
        Condition c = rw.writeLock().newCondition();
        List<String> order = new ArrayList<>();
        Thread a = start("a", () -> {
            rw.writeLock().lock();
            c.awaitUninterruptibly();
            order.add("a");
            rw.writeLock().unlock();
        });
        while (true) {
            rw.writeLock().lock();
            if (rw.getWaitQueueLength(c) == 1) {
                break;
            }
            rw.writeLock().unlock();
            Thread.yield();
        }
        c.signal();
        System.out.println("  a queued " + rw.hasQueuedThread(a) + ", queue length " + rw.getQueueLength()
                + ", waiting " + rw.getWaitQueueLength(c));
        Thread b = start("b", () -> {
            rw.writeLock().lock();
            order.add("b");
            rw.writeLock().unlock();
        });
        while (!rw.hasQueuedThread(b)) {
            Thread.yield();
        }
        Thread r = start("r", () -> {
            rw.readLock().lock();
            order.add("r");
            rw.readLock().unlock();
        });
        while (!rw.hasQueuedThread(r)) {
            Thread.yield();
        }
        rw.writeLock().unlock();
        a.join();
        b.join();
        r.join();
        System.out.println("  took it in order " + order);
    }

    /** A waiter that a signal chose returns as signalled, though an interrupt or its time comes after. */
    static void signalledThenInterruptedOrLate() throws InterruptedException {
        System.out.println("a signalled waiter, then interrupted or out of time");
        ReentrantLock lock = new ReentrantLock();
        Condition c = lock.newCondition();
        List<String> lines = new ArrayList<>();
        Thread a = start("a", () -> {
            lock.lock();
            try {
                c.await();
                lines.add("  await returned, interrupted " + Thread.currentThread().isInterrupted()
                        + ", holds " + lock.isHeldByCurrentThread());
                Thread.interrupted();
                lines.add("  await(100ms) returned " + c.await(100, TimeUnit.MILLISECONDS)
                        + ", holds " + lock.isHeldByCurrentThread());
                lines.add("  awaitNanos(100ms) left none " + (c.awaitNanos(TimeUnit.MILLISECONDS.toNanos(100)) <= 0));
            } catch (InterruptedException e) {
                lines.add("  await threw");
            } finally {
                lock.unlock();
            }
        });
        lockOnceWaiting(lock, c);
        c.signal();
        a.interrupt();
        lock.unlock();
        for (int round = 0; round < 2; round++) {
            lockOnceWaiting(lock, c);
            c.signal();
            long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(150);
            while (System.nanoTime() < end) {
                Thread.onSpinWait();
            }
            lock.unlock();
        }
        a.join();
        lines.forEach(System.out::println);
    }

    public static void main(String[] args) throws Exception {
        Thread.ofVirtual().start(() -> {
            try {
                signalOne();
                signalAll();
                interrupted();
                uninterruptible();
                timed();
                writeLockCondition();
                signalQueuesTheWaiter(true);
                signalQueuesTheWaiter(false);
                writeConditionQueuesTheWaiter();
                signalledThenInterruptedOrLate();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}
