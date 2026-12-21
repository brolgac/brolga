package brolga.internal;

/**
 * The running task's {@code Thread}, which the runtime keeps for each task in a program that can
 * run more than one. A program with one thread keeps its threads in the library instead.
 */
public final class ThreadSlot {
    private ThreadSlot() {
    }

    /** The running task's thread, or null before it first asks. */
    public static native Thread get();

    public static native void set(Thread thread);
}
