package java.util.concurrent;

import java.util.TreeSet;
import java.util.concurrent.locks.LockSupport;

/**
 * A daemon thread that runs actions, each when its time comes: the time-outs and delays of
 * {@code CompletableFuture} and the common pool, or those of one other {@link ForkJoinPool}.
 */
final class Delayer implements Runnable {
    /** An action and the {@code nanoTime} to run it at. */
    static final class Timeout implements Comparable<Timeout> {
        private static long made;

        private final long at;
        private final long order = made++;
        final Runnable action;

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

    private static Delayer common;

    private final String name;
    private final TreeSet<Timeout> timeouts = new TreeSet<>();
    private Thread thread;
    private boolean ended;

    /** The thread is started for the first action. */
    Delayer(String name) {
        this.name = name;
    }

    /** The one that the common pool and {@code CompletableFuture} share. */
    static Delayer common() {
        if (common == null) {
            common = new Delayer("ForkJoinPool.commonPool-delayScheduler");
        }
        return common;
    }

    /** The time after a delay. Half the range keeps any two times' difference within a long. */
    static long time(long nanos) {
        return System.nanoTime() + Math.max(0, Math.min(nanos, Long.MAX_VALUE / 2));
    }

    /** Runs {@code action} on the delayer's thread after {@code nanos}. */
    Timeout after(long nanos, Runnable action) {
        return at(time(nanos), action);
    }

    /** Runs {@code action} on the delayer's thread at a time that {@link #time} gave. */
    Timeout at(long time, Runnable action) {
        Timeout timeout = new Timeout(time, action);
        timeouts.add(timeout);
        if (thread == null) {
            thread = Thread.ofPlatform()
                    .name(name)
                    .daemon(true)
                    .inheritInheritableThreadLocals(false)
                    .start(this);
        } else if (timeouts.first() == timeout) {
            LockSupport.unpark(thread);
        }
        return timeout;
    }

    /** Drops an action, and returns whether it was still to run. */
    boolean cancel(Timeout timeout) {
        boolean soonest = !timeouts.isEmpty() && timeouts.first() == timeout;
        boolean waited = timeouts.remove(timeout);
        if (waited && soonest) {
            // Its timed park would otherwise hide a deadlock until the cancelled time.
            LockSupport.unpark(thread);
        }
        return waited;
    }

    /** How many actions are still to run. */
    int size() {
        return timeouts.size();
    }

    /** The actions still to run, the soonest first. */
    Timeout[] waiting() {
        return timeouts.toArray(new Timeout[0]);
    }

    /** Lets the thread end. No action is added after this. */
    void end() {
        ended = true;
        LockSupport.unpark(thread);
    }

    @Override
    public void run() {
        while (!ended) {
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
                    // Code of the program ran and threw. The other actions still have to run.
                }
            }
        }
    }
}
