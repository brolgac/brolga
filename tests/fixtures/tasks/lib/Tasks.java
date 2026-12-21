import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What the task fixtures use to start, yield to and count threads, written with the public
 * {@code Thread} API only, so the same class runs on the JVM and under brolgac. The tests run
 * the JVM with one carrier, where virtual threads run in the FIFO order brolgac's do.
 */
public final class Tasks {
    private static final List<Thread> started = new ArrayList<>();

    private Tasks() {
    }

    /** Starts a virtual thread that runs {@code task}. The caller keeps running. */
    public static void start(Runnable task) {
        started.add(Thread.ofVirtual().start(Objects.requireNonNull(task)));
    }

    /**
     * Starts a platform daemon thread, for a fixture where another thread must run while a
     * virtual thread is pinned to the JVM's only carrier, as it is in a class initializer.
     */
    public static void startPlatform(Runnable task) {
        started.add(Thread.ofPlatform().daemon().start(Objects.requireNonNull(task)));
    }

    /**
     * On the JVM, a virtual thread that yields in a loop keeps the carrier's local queue full,
     * and the pool then never takes a thread woken from outside it, such as a thread in
     * {@code exit} that a hook thread's end wakes. So after {@value #SPIN} yields in a row, a
     * thread sleeps for a millisecond. The fixtures print nothing in such loops.
     */
    private static final int SPIN = 1000;

    private static final ThreadLocal<int[]> yields = ThreadLocal.withInitial(() -> new int[1]);

    /** Lets the threads that are ready run, then returns. */
    public static void yieldNow() {
        int[] count = yields.get();
        if (++count[0] < SPIN) {
            Thread.yield();
            return;
        }
        count[0] = 0;
        try {
            Thread.sleep(1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** How many threads started here have not ended. */
    public static int live() {
        started.removeIf(task -> !task.isAlive());
        return started.size();
    }
}
