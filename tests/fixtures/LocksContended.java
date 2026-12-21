import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Threads that contend for a ReentrantLock: queue reporting, a fair lock's first-come order, a
 * timed tryLock that does not take a fair lock past a waiter, interrupts, and timeouts. Each step waits for the state it needs, so the output depends
 * only on what the API documentation specifies.
 */
public class LocksContended {
    static void queued(ReentrantLock lock, Thread t) {
        while (!lock.hasQueuedThread(t)) {
            Thread.yield();
        }
    }

    static Thread start(String name, Runnable body) {
        return Thread.ofVirtual().name(name).start(body);
    }

    static void queueReporting() throws InterruptedException {
        System.out.println("queue reporting");
        ReentrantLock lock = new ReentrantLock();
        lock.lock();
        Thread b = start("b", () -> {
            lock.lock();
            System.out.println("  b took it, holds " + lock.getHoldCount());
            lock.unlock();
        });
        queued(lock, b);
        System.out.println("  queued " + lock.hasQueuedThreads() + " " + lock.getQueueLength()
                + " " + lock.hasQueuedThread(b) + " " + lock.hasQueuedThread(Thread.currentThread()));
        System.out.println("  b is " + b.getState());
        System.out.println("  " + lock.toString().replaceAll("@[0-9a-f]+", "@H"));
        lock.unlock();
        b.join();
        System.out.println("  after: queued " + lock.hasQueuedThreads() + " " + lock.getQueueLength()
                + ", locked " + lock.isLocked());
    }

    static void fairOrder() throws InterruptedException {
        System.out.println("fair order");
        ReentrantLock lock = new ReentrantLock(true);
        lock.lock();
        List<Thread> threads = new ArrayList<>();
        for (String name : List.of("first", "second", "third")) {
            Thread t = start(name, () -> {
                lock.lock();
                System.out.println("  " + Thread.currentThread().getName() + " took it");
                lock.unlock();
            });
            queued(lock, t);
            threads.add(t);
        }
        System.out.println("  queue length " + lock.getQueueLength());
        lock.unlock();
        for (Thread t : threads) {
            t.join();
        }
    }

    static volatile boolean open;

    /**
     * After the release, b either still waits or holds the lock until main opens the gate, so the
     * timed tryLock always finds b ahead of it. That an untimed tryLock takes the free lock past b
     * needs b still queued, which the JVM cannot hold; fixture tasks/LocksBarge shows it natively.
     */
    static void barging() throws InterruptedException {
        System.out.println("timed tryLock behind a waiter on a fair lock");
        ReentrantLock lock = new ReentrantLock(true);
        lock.lock();
        open = false;
        Thread b = start("b", () -> {
            lock.lock();
            while (!open) {
                Thread.yield();
            }
            lock.unlock();
        });
        queued(lock, b);
        lock.unlock();
        System.out.println("  timed tryLock(0) with b ahead: " + lock.tryLock(0, TimeUnit.SECONDS));
        open = true;
        b.join();
    }

    static void interruptible() throws InterruptedException {
        System.out.println("lockInterruptibly, interrupted while queued");
        ReentrantLock lock = new ReentrantLock();
        lock.lock();
        Thread b = start("b", () -> {
            try {
                lock.lockInterruptibly();
                System.out.println("  b took it");
            } catch (InterruptedException e) {
                System.out.println("  b interrupted, holds " + lock.isHeldByCurrentThread()
                        + ", status " + Thread.currentThread().isInterrupted());
            }
        });
        queued(lock, b);
        b.interrupt();
        b.join();
        System.out.println("  queue length " + lock.getQueueLength() + ", held by me " + lock.isHeldByCurrentThread());
        lock.unlock();
    }

    static void uninterruptible() throws InterruptedException {
        System.out.println("lock, interrupted while queued");
        ReentrantLock lock = new ReentrantLock();
        lock.lock();
        Thread b = start("b", () -> {
            lock.lock();
            System.out.println("  b took it, interrupted " + Thread.currentThread().isInterrupted());
            lock.unlock();
        });
        queued(lock, b);
        b.interrupt();
        for (int i = 0; i < 20; i++) {
            Thread.yield();
        }
        System.out.println("  b still queued " + lock.hasQueuedThread(b));
        lock.unlock();
        b.join();
    }

    static void timeout() throws InterruptedException {
        System.out.println("timed tryLock that runs out");
        ReentrantLock lock = new ReentrantLock();
        lock.lock();
        Thread b = start("b", () -> {
            try {
                System.out.println("  b tryLock(20ms): " + lock.tryLock(20, TimeUnit.MILLISECONDS));
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        });
        b.join();
        System.out.println("  queue length " + lock.getQueueLength());
        lock.unlock();
    }

    static void reentrantWhileOthersWait() throws InterruptedException {
        System.out.println("a fair owner takes its lock again past waiters");
        ReentrantLock lock = new ReentrantLock(true);
        lock.lock();
        Thread b = start("b", () -> {
            lock.lock();
            System.out.println("  b took it");
            lock.unlock();
        });
        queued(lock, b);
        lock.lock();
        System.out.println("  holds " + lock.getHoldCount());
        lock.unlock();
        lock.unlock();
        b.join();
    }

    public static void main(String[] args) throws Exception {
        Thread.ofVirtual().start(() -> {
            try {
                queueReporting();
                fairOrder();
                barging();
                interruptible();
                uninterruptible();
                timeout();
                reentrantWhileOthersWait();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}
