package java.util.concurrent;

import java.util.TreeSet;
import java.util.concurrent.locks.LockSupport;

/** The daemon thread that runs a future's time-outs, each when its time comes. */
final class Delayer implements Runnable {
    /** An action and the {@code nanoTime} to run it at. */
    static final class Timeout implements Comparable<Timeout> {
        private static long made;

        private final long at;
        private final long order = made++;
        private final Runnable action;

        private Timeout(long at, Runnable action) {
            this.at = at;
            this.action = action;
        }

        @Override
        public int compareTo(Timeout other) {
            int sooner = Long.signum(at - other.at);
            return sooner != 0 ? sooner : Long.signum(order - other.order);
        }
    }

    private static final TreeSet<Timeout> timeouts = new TreeSet<>();
    private static Thread thread;

    private Delayer() {
    }

    /** Runs {@code action} on the delayer's thread after {@code nanos}. */
    static Timeout after(long nanos, Runnable action) {
        // Half the range keeps any two times' difference within a long.
        long delay = Math.max(0, Math.min(nanos, Long.MAX_VALUE / 2));
        Timeout timeout = new Timeout(System.nanoTime() + delay, action);
        timeouts.add(timeout);
        if (thread == null) {
            thread = Thread.ofPlatform()
                    .name("ForkJoinPool.commonPool-delayScheduler")
                    .daemon(true)
                    .inheritInheritableThreadLocals(false)
                    .start(new Delayer());
        } else if (timeouts.first() == timeout) {
            LockSupport.unpark(thread);
        }
        return timeout;
    }

    static void cancel(Timeout timeout) {
        boolean soonest = !timeouts.isEmpty() && timeouts.first() == timeout;
        if (timeouts.remove(timeout) && soonest) {
            // Its timed park would otherwise hide a deadlock until the cancelled time.
            LockSupport.unpark(thread);
        }
    }

    @Override
    public void run() {
        while (true) {
            Thread.interrupted();
            if (timeouts.isEmpty()) {
                LockSupport.park(this);
                continue;
            }
            Timeout next = timeouts.first();
            long left = next.at - System.nanoTime();
            if (left > 0) {
                LockSupport.parkNanos(this, left);
            } else {
                timeouts.remove(next);
                try {
                    next.action.run();
                } catch (Throwable thrown) {
                    // A subclass's override ran and threw. The other time-outs still have to fire.
                }
            }
        }
    }
}
