package brolga.internal;

/**
 * Memory that {@code java.lang.foreign} reads and writes: blocks outside the heap, which it
 * allocates here, and the elements of primitive arrays. Nothing here checks an address or a
 * length, so a caller checks the segment first. The compiler makes each load and store one
 * instruction.
 *
 * <p>A place is a {@code base} and a number. Outside the heap the base is null and the number is
 * the address. In an array the base is what {@link #heapBase} gave and the number counts from the
 * start of the object, whose elements begin at {@link #elementsOffset}.
 */
public final class NativeMemory {
    private NativeMemory() {
    }

    /**
     * Returns the address of {@code size} zeroed bytes, aligned for any primitive, or 0 when the
     * system refuses. A {@code permanent} block is never freed.
     */
    public static native long allocate(long size, boolean permanent);

    public static native void free(long address);

    /** {@code array} itself. The compiler takes no other value for a base that is not null. */
    public static native Object heapBase(Object array);

    /**
     * {@code value} itself. Only what is 0 or null in every segment of a program with no segment
     * over an array goes through it, and there the compiler leaves the read out.
     */
    public static native Object heapOnly(Object value);

    public static native long heapOnly(long value);

    /** How far from the start of an array object its first element is. */
    public static native long elementsOffset();

    /**
     * The address of a place, for C. It holds only as long as the caller holds {@code base}.
     */
    public static native long address(Object base, long at);

    /**
     * Copies {@code bytes} bytes, as if through a temporary. A {@code unit} of 2, 4 or 8
     * reverses the bytes of each element of that size, and one of 1 leaves them alone.
     */
    public static native void copy(Object fromBase, long from, Object toBase, long to, long bytes, int unit);

    /**
     * Copies {@code count} elements of a primitive array, from {@code index} on, to a place.
     * The array must hold them.
     */
    public static native void copyFromArray(
            Object array, int index, Object toBase, long to, int count, boolean reversed);

    /**
     * Copies {@code count} elements into a primitive array, from {@code index} on. The array must
     * have room for them.
     */
    public static native void copyToArray(
            Object fromBase, long from, Object array, int index, int count, boolean reversed);

    /**
     * The type descriptor of the elements of {@code array}, such as {@code 'I'}, when it is an
     * array of a primitive type, and 0 when it is anything else.
     */
    public static native int primitiveElement(Object array);

    /** The length of an array. */
    public static native int arrayLength(Object array);

    public static native void fill(Object base, long at, long bytes, byte value);

    /** The offset of the first byte that differs between two ranges, or -1 when none does. */
    public static native long mismatch(Object firstBase, long first, Object secondBase, long second, long bytes);

    public static native byte getByte(Object base, long at);

    public static native short getShort(Object base, long at);

    public static native int getInt(Object base, long at);

    public static native long getLong(Object base, long at);

    public static native float getFloat(Object base, long at);

    public static native double getDouble(Object base, long at);

    public static native void putByte(Object base, long at, byte value);

    public static native void putShort(Object base, long at, short value);

    public static native void putInt(Object base, long at, int value);

    public static native void putLong(Object base, long at, long value);

    public static native void putFloat(Object base, long at, float value);

    public static native void putDouble(Object base, long at, double value);
}
