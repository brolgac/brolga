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
     * Whether tasks can be submitted to {@code CompletableFuture}'s common pool. Only then do
     * untimed {@code Condition} and blocking-queue waits check whether the running thread is a
     * common-pool worker.
     */
    public static boolean commonPool() {
        throw new AssertionError("the compiler folds every Threads.commonPool()");
    }
}
