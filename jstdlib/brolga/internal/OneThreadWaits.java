package brolga.internal;

import java.time.Duration;

/**
 * What a wait does in a program with one thread. A {@code java.util.concurrent.locks} class does
 * not wait for another thread: A wait with a time limit sleeps for it, as the JVM's does when no other thread
 * acts. A wait that only another thread could end throws the {@link Error} of {@link #forever},
 * which names the call and the limit.
 */
public final class OneThreadWaits {
    private OneThreadWaits() {
    }

    /** Sleeps for {@code nanos}; zero or less returns at once. */
    public static void pause(long nanos) throws InterruptedException {
        if (nanos > 0) {
            Thread.sleep(Duration.ofNanos(nanos));
        }
    }

    /**
     * Ends the program with the deadlock report, for a future's untimed wait in a program with one
     * thread. It never returns: the result only lets a caller write {@code throw}.
     */
    public static Error deadlock() {
        Thread current = Thread.currentThread();
        System.out.flush();
        System.err.print("Deadlock: no runnable threads\n  \"" + current.getName() + "\" #"
                + current.threadId() + " parked\n");
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            String type = frame.getClassName();
            if (!type.startsWith("java.") && !type.startsWith("jdk.") && !type.startsWith("brolga.internal.")) {
                System.err.print("      at " + frame + "\n");
                break;
            }
        }
        Runtime.getRuntime().halt(1);
        return new AssertionError("halt returned");
    }

    /** The error to throw for a call that only another thread could end. */
    public static Error forever(String call) {
        return new Error(
                call + " would wait for another thread, which these locks do not support yet");
    }
}
