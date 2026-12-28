package brolga.internal.foreign;

/** The values in a struct or union: the offset and type of each, every pair of them once. */
final class Members {
    /** The largest layout whose members a calling convention looks at: four doubles. */
    static final int LARGEST = 32;
    /** An integer or a floating-point number of 1, 2, 4 or 8 bytes. */
    private static final int TYPES = 16;

    /** For each member its offset, whether it is floating-point, and its size. */
    final int[] triples = new int[3 * LARGEST * TYPES];
    int count;
    /** Whether there is an array without elements, which C compilers for AArch64 look at. */
    boolean emptyArray;
    private final boolean[] seen = new boolean[LARGEST * TYPES];

    void add(int offset, boolean floating, int size) {
        int width = size == 8 ? 3 : size >> 1;
        int key = offset * TYPES + (floating ? 4 : 0) + width;
        if (!seen[key]) {
            seen[key] = true;
            triples[3 * count] = offset;
            triples[3 * count + 1] = floating ? 1 : 0;
            triples[3 * count + 2] = size;
            count++;
        }
    }
}
