package brolga.internal;

/** Stands in for the library's class so that javac accepts a program that names it. */
public class WaitQueue {
    public static int limit = 4;

    public int size() {
        return 0;
    }

    public static String describe(long handle) {
        return "stub " + handle;
    }
}
