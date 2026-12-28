package brolga.internal;

/**
 * Facts about the whole program that the compiler decides and folds into each caller. Each may
 * only be the condition of an {@code if}, and reachability follows its {@code true} arm only in a
 * program where it holds. The bodies never run: IR verification fails if a call is left.
 */
public final class Threads {
    private Threads() {
    }

    /**
     * Whether more than one thread can run Java code: the program can start a thread, or observe
     * who holds a monitor. The compiler replaces each test of it with the arm the program's mode
     * takes.
     */
    public static boolean cooperative() {
        throw new AssertionError("the compiler folds every Threads.cooperative()");
    }

    /**
     * Whether an uncaught exception needs its {@code Thread}: the program can set an
     * uncaught-exception handler, create a thread group, or rename a thread, so the exception's
     * report depends on the thread it escaped.
     */
    public static boolean uncaughtNeedsThread() {
        throw new AssertionError("the compiler folds every Threads.uncaughtNeedsThread()");
    }

    /**
     * Whether a pool of fork/join workers can start one. Only then do untimed {@code Condition}
     * and blocking-queue waits check whether the running thread is such a worker.
     */
    public static boolean taskPool() {
        throw new AssertionError("the compiler folds every Threads.taskPool()");
    }

    /**
     * Whether the program names a fork/join class: it reaches one of their methods, or tests or
     * casts for one.
     */
    public static boolean forkJoin() {
        throw new AssertionError("the compiler folds every Threads.forkJoin()");
    }

    /**
     * Whether the program's {@code java.util.Properties} of system properties can exist, so that
     * a property may differ from what the program was started with.
     */
    public static boolean systemProperties() {
        throw new AssertionError("the compiler folds every Threads.systemProperties()");
    }
}
