package brolga.internal;

/**
 * The name of the thread that runs Java code in a program with one thread, which the JVM puts in
 * the message a failed class records. A class of its own, so that reading it reaches no thread
 * machinery.
 */
public final class RunningThread {
    private RunningThread() {}

    /** "main", or the name of the shutdown hook that is running. */
    public static String name = "main";
}
