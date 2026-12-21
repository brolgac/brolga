import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Threads that wait on a CountDownLatch and a Semaphore: a latch that opens for every waiter,
 * timed and interrupted waits, a fair semaphore that lets waiters go first except to an untimed
 * tryAcquire, a nonfair one that gives free permits to a thread that asks, a first waiter that
 * asks for more than there are and keeps the others waiting, permits passed down the queue, a
 * first waiter that is interrupted or whose time runs out, a latch's first waiter interrupted or
 * timed out as the latch opens, and one release that serves two requests. Each step waits for the
 * state it needs, and no step loops on a thread whose wait has a time limit that could run out,
 * so the output depends only on what the API documentation specifies and not on how long anything
 * takes.
 */
public class LatchSemaphoreThreads {
    interface Body {
        void run() throws Exception;
    }

    static Thread start(String name, Body body) {
        return Thread.ofVirtual().name(name).start(() -> {
            try {
                body.run();
            } catch (Exception e) {
                System.out.println("  " + Thread.currentThread().getName() + ": " + e);
            }
        });
    }

    static void queued(Semaphore s, int length) {
        while (s.getQueueLength() < length) {
            Thread.yield();
        }
    }

    static void waiting(Thread t) {
        while (t.getState() != Thread.State.WAITING && t.getState() != Thread.State.TIMED_WAITING) {
            Thread.yield();
        }
    }

    static void settle() {
        for (int i = 0; i < 20; i++) {
            Thread.yield();
        }
    }

    static final class Listed extends Semaphore {
        Listed(int permits, boolean fair) {
            super(permits, fair);
        }

        String queue() {
            Collection<Thread> threads = getQueuedThreads();
            List<String> names = new ArrayList<>();
            for (Thread t : threads) {
                names.add(t.getName());
            }
            return names.toString();
        }
    }

    static void latch() throws InterruptedException {
        System.out.println("latch");
        CountDownLatch latch = new CountDownLatch(2);
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String name = "w" + i;
            Thread t = start(name, () -> {
                latch.await();
                System.out.println("  " + name + " passed, count " + latch.getCount());
            });
            waiting(t);
            threads.add(t);
        }
        Thread timed = start("timed", () -> System.out.println("  timed: " + latch.await(1, TimeUnit.DAYS)));
        waiting(timed);
        threads.add(timed);
        latch.countDown();
        settle();
        System.out.println("  count " + latch.getCount() + ", w0 " + threads.get(0).getState());
        latch.countDown();
        for (Thread t : threads) {
            t.join();
        }
        System.out.println("  " + latch.toString().replaceAll("@[0-9a-f]+", "@H"));

        CountDownLatch closed = new CountDownLatch(1);
        Thread interrupted = start("interrupted", () -> {
            try {
                closed.await();
            } catch (InterruptedException e) {
                System.out.println("  interrupted: " + e + ", status " + Thread.currentThread().isInterrupted());
            }
        });
        waiting(interrupted);
        interrupted.interrupt();
        interrupted.join();
        Thread interruptedTimed = start("interruptedTimed", () -> {
            try {
                closed.await(1, TimeUnit.DAYS);
            } catch (InterruptedException e) {
                System.out.println("  interrupted timed: " + e);
            }
        });
        waiting(interruptedTimed);
        interruptedTimed.interrupt();
        interruptedTimed.join();
        Thread runsOut = start("runsOut", () -> System.out.println("  20ms: " + closed.await(20, TimeUnit.MILLISECONDS)));
        runsOut.join();
        Thread last = start("last", () -> System.out.println("  last: " + closed.await(1, TimeUnit.DAYS)));
        waiting(last);
        closed.countDown();
        closed.countDown();
        last.join();
        System.out.println("  count " + closed.getCount());
    }

    static void headBlocks(boolean fair) throws InterruptedException {
        System.out.println("a first waiter that wants three, fair=" + fair);
        Listed s = new Listed(1, fair);
        Thread big = start("big", () -> {
            s.acquire(3);
            System.out.println("  big took 3, left " + s.availablePermits());
        });
        queued(s, 1);
        Thread small = start("small", () -> {
            s.acquire();
            System.out.println("  small took 1, left " + s.availablePermits());
        });
        if (fair) {
            queued(s, 2);
            System.out.println("  queue " + s.getQueueLength() + " " + s.queue() + ", permits " + s.availablePermits());
        } else {
            small.join();
            System.out.println("  queue " + s.getQueueLength() + " " + s.queue() + ", permits " + s.availablePermits());
        }
        System.out.println("  timed tryAcquire(1, 0s): " + s.tryAcquire(1, 0, TimeUnit.SECONDS));
        System.out.println("  tryAcquire(): " + s.tryAcquire() + ", permits " + s.availablePermits());
        s.release();
        settle();
        System.out.println("  after one release: queue " + s.getQueueLength() + ", permits " + s.availablePermits()
                + ", big " + big.getState());
        s.release(2);
        big.join();
        System.out.println("  queue " + s.getQueueLength() + ", permits " + s.availablePermits());
        s.release();
        small.join();
        System.out.println("  queue " + s.hasQueuedThreads() + " " + s.getQueueLength() + ", permits " + s.availablePermits());
    }

    static void passedDown() throws InterruptedException {
        System.out.println("permits passed down the queue");
        Listed s = new Listed(0, true);
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            String name = "p" + i;
            threads.add(start(name, () -> {
                s.acquire(2);
                System.out.println("  " + name + " took 2");
            }));
            queued(s, i + 1);
        }
        System.out.println("  queue " + s.queue());
        s.release(5);
        threads.get(0).join();
        threads.get(1).join();
        settle();
        System.out.println("  queue " + s.queue() + ", permits " + s.availablePermits());
        s.release(3);
        threads.get(2).join();
        threads.get(3).join();
        System.out.println("  permits " + s.availablePermits());
    }

    static void interrupts() throws InterruptedException {
        System.out.println("interrupts and time-outs");
        Semaphore s = new Semaphore(0);
        Thread a = start("a", () -> s.acquire());
        queued(s, 1);
        a.interrupt();
        a.join();
        System.out.println("  queue " + s.getQueueLength());
        Thread b = start("b", () -> {
            s.acquireUninterruptibly(2);
            System.out.println("  b took 2, interrupted " + Thread.currentThread().isInterrupted());
        });
        queued(s, 1);
        b.interrupt();
        settle();
        System.out.println("  b " + b.getState() + ", queue " + s.getQueueLength());
        s.release(2);
        b.join();
        Thread c = start("c", () -> System.out.println("  c tryAcquire(20ms): " + s.tryAcquire(20, TimeUnit.MILLISECONDS)));
        c.join();
        Thread d = start("d", () -> s.tryAcquire(2, 1, TimeUnit.DAYS));
        queued(s, 1);
        d.interrupt();
        d.join();
        System.out.println("  queue " + s.getQueueLength() + ", permits " + s.availablePermits());
    }

    /**
     * The first waiter, which wants more than there is, leaves by an interrupt, and the waiter
     * behind it takes the permit it was holding back.
     */
    static void firstInterrupted() throws InterruptedException {
        System.out.println("a first waiter that is interrupted");
        Semaphore s = new Semaphore(1);
        Thread first = start("first", () -> s.acquire(3));
        queued(s, 1);
        s.acquire();
        Thread next = start("next", () -> {
            s.acquire();
            System.out.println("  next took 1");
        });
        queued(s, 2);
        s.release();
        settle();
        System.out.println("  next " + next.getState() + ", queue " + s.getQueueLength() + ", permits "
                + s.availablePermits());
        first.interrupt();
        first.join();
        next.join();
        System.out.println("  queue " + s.getQueueLength() + ", permits " + s.availablePermits());
    }

    /**
     * The first waiter's time runs out while a waiter behind it is held back, and that waiter
     * then takes the permit. Neither waits in a loop on the other, and the results print only
     * after both end, so the output is the same whenever the time runs out.
     */
    static void firstTimesOut() throws InterruptedException {
        System.out.println("a first waiter whose time runs out");
        Semaphore s = new Semaphore(0);
        boolean[] firstGot = new boolean[1];
        Thread first = start("first", () -> firstGot[0] = s.tryAcquire(3, 20, TimeUnit.MILLISECONDS));
        Thread next = start("next", () -> s.acquire());
        Thread.yield();
        s.release();
        first.join();
        next.join();
        System.out.println("  first got 3: " + firstGot[0] + ", queue " + s.getQueueLength() + ", permits "
                + s.availablePermits());
    }

    /**
     * Two waiters queued behind a first one, which an interrupt ends in the same step that opens
     * the latch. The first throws, and the others pass.
     */
    static void latchHeadInterrupted() throws InterruptedException {
        System.out.println("a latch's first waiter interrupted as it opens");
        CountDownLatch latch = new CountDownLatch(1);
        Thread head = start("head", () -> latch.await());
        waiting(head);
        List<Thread> followers = followers(latch);
        head.interrupt();
        latch.countDown();
        head.join();
        for (Thread t : followers) {
            t.join();
        }
    }

    /**
     * The first waiter's time runs out while this thread runs on and opens the latch, so the
     * waiter finds it open when it next runs, and the others pass behind it. Threads switch only
     * at waits: after the one yield that lets the three queue, this thread does not wait until
     * the latch is open, so the order is fixed however long anything takes.
     */
    static void latchHeadTimesOut() throws InterruptedException {
        System.out.println("a latch's first waiter whose time runs out as it opens");
        CountDownLatch latch = new CountDownLatch(1);
        boolean[] passed = new boolean[1];
        Thread head = start("head", () -> passed[0] = latch.await(20, TimeUnit.MILLISECONDS));
        List<Thread> followers = new ArrayList<>();
        for (String name : List.of("f0", "f1")) {
            followers.add(start(name, () -> {
                latch.await();
                System.out.println("  " + name + " passed");
            }));
        }
        Thread.yield();
        long end = System.nanoTime() + 40_000_000L;
        while (System.nanoTime() < end) {
            // Runs past the first waiter's time without letting it run.
        }
        latch.countDown();
        head.join();
        for (Thread t : followers) {
            t.join();
        }
        System.out.println("  head passed: " + passed[0]);
    }

    /** Two waiters on {@code latch}, each seen waiting before the next starts. */
    static List<Thread> followers(CountDownLatch latch) {
        List<Thread> followers = new ArrayList<>();
        for (String name : List.of("f0", "f1")) {
            Thread t = start(name, () -> {
                latch.await();
                System.out.println("  " + name + " passed");
            });
            waiting(t);
            followers.add(t);
        }
        return followers;
    }

    /** One release serves the first of two requests of different sizes, then both at once. */
    static void releaseServesTwo(boolean fair) throws InterruptedException {
        System.out.println("one release for two requests, fair=" + fair);
        Semaphore s = new Semaphore(0, fair);
        Thread two = start("two", () -> {
            s.acquire(2);
            System.out.println("  two took 2");
        });
        queued(s, 1);
        Thread three = start("three", () -> {
            s.acquire(3);
            System.out.println("  three took 3");
        });
        queued(s, 2);
        s.release(4);
        two.join();
        settle();
        System.out.println("  queue " + s.getQueueLength() + ", permits " + s.availablePermits() + ", three "
                + three.getState());
        s.release(1);
        three.join();
        Thread big = start("big", () -> {
            s.acquire(3);
            System.out.println("  big took 3");
        });
        queued(s, 1);
        Thread small = start("small", () -> {
            s.acquire(1);
            System.out.println("  small took 1");
        });
        queued(s, 2);
        s.release(4);
        big.join();
        small.join();
        System.out.println("  queue " + s.getQueueLength() + ", permits " + s.availablePermits());
    }

    public static void main(String[] args) throws Exception {
        Thread.ofVirtual().start(() -> {
            try {
                latch();
                headBlocks(false);
                headBlocks(true);
                passedDown();
                interrupts();
                firstInterrupted();
                firstTimesOut();
                latchHeadInterrupted();
                latchHeadTimesOut();
                releaseServesTwo(false);
                releaseServesTwo(true);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}
