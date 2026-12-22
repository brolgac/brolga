package java.util.zip;

/** The range check of the checksum classes. */
final class ByteRange {
    private ByteRange() {}

    /** Throws unless the range lies inside the array. A null array is a NullPointerException. */
    static void check(byte[] bytes, int offset, int length) {
        if (offset < 0 || length < 0 || offset > bytes.length - length) {
            throw new ArrayIndexOutOfBoundsException("Range [" + offset + ", " + offset + " + "
                    + length + ") out of bounds for length " + bytes.length);
        }
    }
}
