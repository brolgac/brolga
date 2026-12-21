import java.util.Collection;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * CountDownLatch and Semaphore used by the one thread that runs, and by a shutdown hook, which
 * the JVM runs as another thread: counts, permits below zero and at the ends of an int, the
 * documented exceptions and the order of their checks, interrupts, and waits whose time runs out.
 * Hash codes and elapsed times are not printed, and an implicit NullPointerException prints
 * without its message.
 */
public class LatchSemaphoreOneThread {
    interface Step {
        Object run() throws Exception;
    }

    static void show(String label, Step step) {
        try {
            System.out.println(label + ": " + step.run());
        } catch (Throwable e) {
            boolean implicit = e instanceof NullPointerException
                    && (e.getMessage() == null || e.getMessage().startsWith("Cannot "));
            System.out.println(label + ": " + e.getClass().getName() + (implicit ? "" : ": " + e.getMessage()));
        }
    }

    static void interrupted(String label, Step step) {
        Thread.currentThread().interrupt();
        show(label, step);
        System.out.println("  still interrupted: " + Thread.interrupted());
    }

    static String text(Object o) {
        return o.toString().replaceAll("@[0-9a-f]+", "@H");
    }

    static final class Reducible extends Semaphore {
        Reducible(int permits) {
            super(permits);
        }

        void reduce(int by) {
            reducePermits(by);
        }

        Collection<Thread> queued() {
            return getQueuedThreads();
        }
    }

    static void latches() {
        show("latch -1", () -> new CountDownLatch(-1));
        show("latch 0", () -> text(new CountDownLatch(0)));
        show("latch max", () -> new CountDownLatch(Integer.MAX_VALUE).getCount());
        show("latch subclass", () -> text(new CountDownLatch(4) {}));
        CountDownLatch latch = new CountDownLatch(2);
        System.out.println(text(latch) + " " + latch.getCount());
        show("await(0) open? ", () -> latch.await(0, TimeUnit.SECONDS));
        show("await(-1ms)", () -> latch.await(-1, TimeUnit.MILLISECONDS));
        show("await(MIN days)", () -> latch.await(Long.MIN_VALUE, TimeUnit.DAYS));
        show("await(3ms)", () -> {
            long start = System.nanoTime();
            boolean open = latch.await(3, TimeUnit.MILLISECONDS);
            return open + " " + (System.nanoTime() - start >= 3_000_000);
        });
        show("await null unit", () -> latch.await(0, null));
        interrupted("await null unit, interrupted", () -> latch.await(1, null));
        interrupted("await interrupted", () -> { latch.await(); return null; });
        interrupted("await timed interrupted", () -> latch.await(Long.MAX_VALUE, TimeUnit.NANOSECONDS));
        latch.countDown();
        System.out.println("after one: " + latch.getCount() + " " + text(latch));
        latch.countDown();
        latch.countDown();
        System.out.println("after three: " + latch.getCount() + " " + text(latch));
        show("await open", () -> { latch.await(); return "passed"; });
        show("await(0) open", () -> latch.await(0, TimeUnit.SECONDS));
        show("await(MAX days) open", () -> latch.await(Long.MAX_VALUE, TimeUnit.DAYS));
        show("await null unit, open", () -> latch.await(1, null));
        interrupted("await open, interrupted", () -> { latch.await(); return "passed"; });
        interrupted("await timed open, interrupted", () -> latch.await(1, TimeUnit.SECONDS));
    }

    static void semaphores() {
        Semaphore s = new Semaphore(2);
        System.out.println(text(s) + " fair=" + s.isFair() + " " + new Semaphore(1, true).isFair() + " "
                + new Semaphore(1, false).isFair());
        System.out.println("queue: " + s.hasQueuedThreads() + " " + s.getQueueLength());
        show("negative", () -> text(new Semaphore(-3)));
        show("subclass", () -> text(new Semaphore(1) {}));
        show("acquire(-1)", () -> { s.acquire(-1); return null; });
        interrupted("acquire(-1), interrupted", () -> { s.acquire(-1); return null; });
        show("acquireUninterruptibly(-1)", () -> { s.acquireUninterruptibly(-1); return null; });
        show("tryAcquire(-1)", () -> s.tryAcquire(-1));
        show("tryAcquire(-1, 1, null)", () -> s.tryAcquire(-1, 1, null));
        interrupted("tryAcquire(-1, 1, null), interrupted", () -> s.tryAcquire(-1, 1, null));
        show("tryAcquire(1, null)", () -> s.tryAcquire(1, null));
        show("tryAcquire(5, 0, null)", () -> s.tryAcquire(5, 0, null));
        interrupted("tryAcquire(1, null), interrupted", () -> s.tryAcquire(1, null));
        show("release(-1)", () -> { s.release(-1); return null; });
        interrupted("tryAcquire timed, interrupted", () -> s.tryAcquire(1, TimeUnit.MILLISECONDS));
        interrupted("acquire, interrupted", () -> { s.acquire(); return s.availablePermits(); });
        interrupted("acquire(0), interrupted", () -> { s.acquire(0); return s.availablePermits(); });
        interrupted("acquireUninterruptibly, interrupted", () -> { s.acquireUninterruptibly(); return s.availablePermits(); });
        interrupted("tryAcquire, interrupted", () -> s.tryAcquire() + " " + s.availablePermits());
        show("tryAcquire none left", () -> s.tryAcquire());
        show("tryAcquire(0) none left", () -> s.tryAcquire(0));
        show("tryAcquire(0, 0s) none left", () -> s.tryAcquire(0, 0, TimeUnit.SECONDS));
        show("tryAcquire(1, 0s) none left", () -> s.tryAcquire(1, 0, TimeUnit.SECONDS));
        show("tryAcquire(1, -5s) none left", () -> s.tryAcquire(1, -5, TimeUnit.SECONDS));
        show("tryAcquire(3ms) none left", () -> {
            long start = System.nanoTime();
            boolean got = s.tryAcquire(3, TimeUnit.MILLISECONDS);
            return got + " " + (System.nanoTime() - start >= 3_000_000);
        });
        show("tryAcquire(2, 3ms) none left", () -> s.tryAcquire(2, 3, TimeUnit.MILLISECONDS));
        show("release(0)", () -> { s.release(0); return s.availablePermits(); });
        s.release();
        s.release(3);
        System.out.println("after releases: " + text(s));
        show("acquire(3)", () -> { s.acquire(3); return s.availablePermits(); });
        show("acquireUninterruptibly(1)", () -> { s.acquireUninterruptibly(1); return s.availablePermits(); });
        show("tryAcquire(2)", () -> s.tryAcquire(2) + " " + s.availablePermits());
        show("tryAcquire(0, 0s)", () -> s.tryAcquire(0, 0, TimeUnit.SECONDS) + " " + s.availablePermits());
        show("release(MAX)", () -> { s.release(Integer.MAX_VALUE); return s.availablePermits(); });
        show("release() at MAX", () -> { s.release(); return s.availablePermits(); });
        show("release(0) at MAX", () -> { s.release(0); return s.availablePermits(); });
        show("release(2) one below MAX", () -> {
            Semaphore near = new Semaphore(Integer.MAX_VALUE - 1);
            String outcome;
            try {
                near.release(2);
                outcome = "released";
            } catch (Error e) {
                outcome = e.toString();
            }
            near.release(1);
            return outcome + ", then " + near.availablePermits();
        });
        show("release(MAX) at 1", () -> {
            Semaphore one = new Semaphore(1);
            try {
                one.release(Integer.MAX_VALUE);
            } catch (Error e) {
                return e + ", still " + one.availablePermits();
            }
            return one.availablePermits();
        });
        show("acquire(MAX) at MAX", () -> { s.acquire(Integer.MAX_VALUE); return s.availablePermits(); });
        show("drain at 0", () -> s.drainPermits() + " " + s.availablePermits());
        s.release(5);
        show("drain", () -> s.drainPermits() + " " + s.availablePermits());

        Reducible r = new Reducible(1);
        show("reduce(-1)", () -> { r.reduce(-1); return r.availablePermits(); });
        show("reduce(3)", () -> { r.reduce(3); return text(r); });
        show("tryAcquire below zero", () -> r.tryAcquire() + " " + r.tryAcquire(0) + " " + r.tryAcquire(0, 0, TimeUnit.SECONDS));
        show("drain below zero", () -> r.drainPermits() + " " + r.availablePermits());
        show("reduce(MAX)", () -> { r.reduce(Integer.MAX_VALUE); return r.availablePermits(); });
        show("reduce(MAX - 1) underflows", () -> { r.reduce(Integer.MAX_VALUE - 1); return r.availablePermits(); });
        show("reduce(1)", () -> { r.reduce(1); return r.availablePermits(); });
        show("reduce(1) at MIN", () -> { r.reduce(1); return r.availablePermits(); });
        show("reduce(0) at MIN", () -> { r.reduce(0); return r.availablePermits(); });
        show("release(MAX) at MIN", () -> { r.release(Integer.MAX_VALUE); return r.availablePermits(); });
        show("queued", () -> r.queued() + " " + r.hasQueuedThreads() + " " + r.getQueueLength());
        show("drain MIN", () -> {
            Semaphore min = new Semaphore(Integer.MIN_VALUE);
            return min.drainPermits() + " " + min.availablePermits();
        });
    }

    public static void main(String[] args) {
        latches();
        semaphores();

        CountDownLatch closed = new CountDownLatch(1);
        Semaphore empty = new Semaphore(0, true);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            show("hook await(2ms)", () -> closed.await(2, TimeUnit.MILLISECONDS));
            closed.countDown();
            show("hook await", () -> { closed.await(); return closed.getCount(); });
            show("hook tryAcquire(2ms)", () -> empty.tryAcquire(2, TimeUnit.MILLISECONDS));
            empty.release(2);
            show("hook acquire(2)", () -> { empty.acquire(2); return text(empty); });
        }));
    }
}
