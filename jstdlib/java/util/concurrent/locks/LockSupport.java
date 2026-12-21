package java.util.concurrent.locks;

import java.util.Objects;
import brolga.internal.Scheduler;
import brolga.internal.ThreadAccess;

/**
 * Parks the running thread until another unparks it, it is interrupted, or its time passes. A
 * thread holds at most one permit. A program that parks or unparks runs its threads as tasks.
 */
public final class LockSupport {
    private LockSupport() {
    }

    public static void unpark(Thread thread) {
        if (thread == null) {
            return;
        }
        long task = ThreadAccess.threads.task(thread);
        if (task >= 0) {
            Scheduler.unpark(task);
        }
    }

    public static void park() {
        parkFor(null, 0);
    }

    public static void park(Object blocker) {
        parkFor(blocker, 0);
    }

    public static void parkNanos(long nanos) {
        if (nanos > 0) {
            parkFor(null, nanos);
        }
    }

    public static void parkNanos(Object blocker, long nanos) {
        if (nanos > 0) {
            parkFor(blocker, nanos);
        }
    }

    /** Parks until the wall clock reads {@code deadline}, measured once, at the call. */
    public static void parkUntil(long deadline) {
        parkUntil(null, deadline);
    }

    public static void parkUntil(Object blocker, long deadline) {
        long now = System.currentTimeMillis();
        if (deadline <= now) {
            return;
        }

        // The deadline is later, so a negative difference overflowed and is longer than any park.
        long millis = deadline - now;
        parkFor(blocker, millis < 0 || millis >= Long.MAX_VALUE / 1_000_000 ? Long.MAX_VALUE
                : millis * 1_000_000);
    }

    public static Object getBlocker(Thread thread) {
        return ThreadAccess.threads.blocker(Objects.requireNonNull(thread));
    }

    public static void setCurrentBlocker(Object blocker) {
        // The thread comes first, because making it is what sets `ThreadAccess.threads`.
        Thread current = Thread.currentThread();
        ThreadAccess.threads.setBlocker(current, blocker);
    }

    /**
     * Parks the running thread with {@code blocker} for up to {@code nanos}, or with no time limit
     * when it is 0. Every park goes through it, so a program that reaches it runs its threads as
     * tasks.
     */
    private static void parkFor(Object blocker, long nanos) {
        Thread current = Thread.currentThread();
        ThreadAccess.threads.setBlocker(current, blocker);
        Scheduler.park(nanos);
        ThreadAccess.threads.setBlocker(current, null);
    }
}
