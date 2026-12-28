package brolga.internal;

/**
 * The calls to C that pass a struct or union by value or variable arguments, or capture
 * {@code errno}, and critical calls. The runtime sorts a signature into registers and stack once, as a plan, and each
 * call fills a block of native memory from it, which a routine of the runtime loads and calls.
 */
public final class NativeCalls {
    private NativeCalls() {
    }

    /**
     * The plan of an encoded signature, which lives as long as the program, or 0 when C cannot
     * take its structs or unions on this processor.
     */
    public static native long plan(int[] shape);

    /** The argument slots a JVM counts for a call of this plan. */
    public static native long planSlots(long plan);

    /**
     * Not 0 when C writes the result of this plan to memory that the caller passes, and 2 when
     * that memory's address travels as an argument does.
     */
    public static native int resultInMemory(long plan);

    /**
     * A block for one call: the function, the bits or the struct's address of each argument, where
     * {@code errno} goes or 0, and where C writes a result or 0.
     */
    public static native long prepare(long plan, long[] values, long function, long capture, long result);

    /** The routine that makes the call of a block, which is its one argument. */
    public static native long entry();

    /** The scalar result of a block's call, from a vector register or a general one. */
    public static native long result(long block, int vector);

    /** Writes the first {@code size} bytes of a struct that came back in registers to {@code address}. */
    public static native void store(long plan, long block, long address, long size);

    public static native void critical(int active);

    public static native void release(long block);
}
