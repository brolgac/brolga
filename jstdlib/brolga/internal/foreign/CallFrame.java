package brolga.internal.foreign;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.SegmentAllocator;

/**
 * One call of a handle that does not call C directly. The compiler passes it the arguments of the
 * {@code invokeExact} in order, then calls {@link #prepare}, then the function at {@link #entry}
 * with what that returned, and then asks for the result by its type.
 */
public abstract class CallFrame {
    public abstract void putByte(byte x);

    public abstract void putChar(char x);

    public abstract void putShort(short x);

    public abstract void putInt(int x);

    public abstract void putLong(long x);

    public abstract void putFloat(float x);

    public abstract void putDouble(double x);

    public abstract void putSegment(MemorySegment x);

    public abstract void putAllocator(SegmentAllocator x);

    /** Checks every argument, and returns the block that describes the call. */
    public abstract long prepare();

    public abstract long entry();

    /** Ends a call that returns nothing. */
    public abstract void end();

    public abstract boolean booleanResult();

    public abstract byte byteResult();

    public abstract char charResult();

    public abstract short shortResult();

    public abstract int intResult();

    public abstract long longResult();

    public abstract float floatResult();

    public abstract double doubleResult();

    public abstract MemorySegment segmentResult();
}
