package brolga.internal;

/**
 * The calls that a build with proof checks adds to each method marked {@code @NoAllocation}. No
 * Java code names this class.
 */
public final class NoAllocationWatch {
    private NoAllocationWatch() {}

    /** Gives the number of allocations made so far, and counts every later one. */
    public static native long begin();

    /**
     * Ends the program when anything was allocated since {@code begin} gave {@code before}, naming
     * {@code method}.
     */
    public static native void check(long before, String method);
}
