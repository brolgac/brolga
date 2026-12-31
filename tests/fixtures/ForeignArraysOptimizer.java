import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import static java.lang.foreign.ValueLayout.*;

// A store through a segment over an array changes the array's elements, and a store to an element
// changes what the segment reads. Each method reads before and after a write through the other, so
// a value the optimizer kept would show. The methods have no handler, so the accesses are taken
// into them.
public class ForeignArraysOptimizer {
    // The class's own constants, so that no initialization guard stands between two reads: a guard
    // counts as a call, after which every element is read again whatever a store did.
    static final ValueLayout.OfBoolean BOOLEAN = JAVA_BOOLEAN;
    static final ValueLayout.OfByte BYTE = JAVA_BYTE;
    static final ValueLayout.OfChar CHAR = JAVA_CHAR;
    static final ValueLayout.OfShort SHORT = JAVA_SHORT;
    static final ValueLayout.OfInt INT = JAVA_INT;
    static final ValueLayout.OfLong LONG = JAVA_LONG;
    static final ValueLayout.OfFloat FLOAT = JAVA_FLOAT;
    static final ValueLayout.OfDouble DOUBLE = JAVA_DOUBLE;
    static final ValueLayout.OfInt INT_UNALIGNED = JAVA_INT_UNALIGNED;
    static final int[] TABLE = {10, 20, 30, 40};
    static final char[] LETTERS = "constant".toCharArray();
    static int[] shared = new int[4];
    final int[] held = {1, 2, 3, 4};

    public static void main(String[] args) throws Throwable {
        var ints = new int[] {1, 2, 3, 4};
        System.out.println("turns " + turns(ints, MemorySegment.ofArray(ints)));
        System.out.println("straight " + straight(ints, MemorySegment.ofArray(ints), 1));
        System.out.println("before loop " + beforeLoop(ints, MemorySegment.ofArray(ints)));
        System.out.println("written only in loop " + loopWrites(ints, MemorySegment.ofArray(ints), 3));
        System.out.println("views " + views(ints, MemorySegment.ofArray(ints).asSlice(4), MemorySegment.ofArray(ints)));
        System.out.println("own " + ownArray(7) + " " + ownArray(9));
        System.out.println("constant " + constant());
        System.out.println("letters " + letters(MemorySegment.ofArray(LETTERS)));
        System.out.println("statics " + statics(MemorySegment.ofArray(shared)));
        System.out.println("field " + field(new ForeignArraysOptimizer()));
        System.out.println("bytes " + bytes(new byte[16]));
        System.out.println("chars " + chars(new char[8]));
        System.out.println("shorts " + shorts(new short[8]));
        System.out.println("floats " + floats(new float[4]));
        System.out.println("longs " + longs(new long[4]));
        System.out.println("doubles " + doubles(new double[4]));
        System.out.println("either kind " + eitherKind());
        System.out.println("join " + join(new int[] {5}, true) + " " + join(new int[] {5}, false));
        System.out.println("bulk " + bulk(new int[4]));
        System.out.println("called " + calledC(new int[8]));
        System.out.println("called in loop " + calledInLoop(new int[2]));
    }

    static long turns(int[] a, MemorySegment s) {
        long sum = 0;
        for (int i = 0; i < 1000; i++) {
            a[1] = i;
            sum = sum * 31 + a[1] + s.getAtIndex(INT, 1);
            s.setAtIndex(INT, 1, i * 3);
            sum = sum * 31 + a[1] + s.getAtIndex(INT, 1);
            a[2] += 5;
            s.set(INT, 8, s.get(INT, 8) + 1);
            sum = sum * 31 + a[2];
        }
        return sum;
    }

    static long straight(int[] a, MemorySegment s, int k) {
        int first = a[k];
        s.setAtIndex(INT, k, first + 100);
        int second = a[k];
        a[k] = 7;
        int third = a[k];
        s.setAtIndex(INT, k, 8);
        return first * 1000000L + second * 10000L + third * 100 + a[k];
    }

    static long beforeLoop(int[] a, MemorySegment s) {
        a[0] = 3;
        long sum = a[0] + a[3];
        for (int i = 0; i < 100; i++) {
            sum += a[0] * 7 + a[3];
            s.set(INT, 0, i);
            s.set(INT, 12, i * 2);
        }
        return sum + a[0] + a[3];
    }

    /** The loop's only write of an element is through the segment. */
    static long loopWrites(int[] a, MemorySegment s, int k) {
        long sum = a[k];
        int i = 0;
        while (a[k] < 500) {
            s.setAtIndex(INT, k, a[k] + 7);
            i++;
        }
        return sum * 1000000 + i * 1000 + a[k];
    }

    static long views(int[] a, MemorySegment slice, MemorySegment whole) {
        long sum = 0;
        for (int i = 0; i < 100; i++) {
            sum = sum * 31 + a[1] + whole.get(INT, 4);
            slice.set(INT, 0, i);
            sum = sum * 31 + a[1] + whole.get(INT, 4) + slice.get(INT, 0);
            whole.set(SHORT, 4, (short) 9);
            sum = sum * 31 + a[1] + slice.get(INT, 0);
        }
        return sum;
    }

    /** An array that nothing but its segment sees, which keeps it in the program. */
    static long ownArray(int x) {
        var a = new int[2];
        var s = MemorySegment.ofArray(a);
        a[0] = x;
        int before = a[0];
        s.set(INT, 0, x * 2);
        int after = a[0];
        s.set(INT, 4, x * 3);
        return before * 10000L + after * 100 + a[1];
    }

    static long constant() {
        int[] a = {5, 6, 7};
        var s = MemorySegment.ofArray(a);
        long sum = a[0] + a[1] * 10 + a[2] * 100;
        s.set(INT, 0, 1);
        s.set(INT, 8, 2);
        sum = sum * 1000 + a[0] + a[1] * 10 + a[2] * 100;
        var t = MemorySegment.ofArray(TABLE);
        for (int i = 0; i < 4; i++) {
            sum += TABLE[i];
            t.setAtIndex(INT, i, i + 1);
            sum = sum * 3 + TABLE[i];
        }
        return sum;
    }

    static String letters(MemorySegment s) {
        char first = LETTERS[0];
        s.set(CHAR, 0, 'K');
        return first + "" + LETTERS[0] + " " + new String(LETTERS) + " " + "constant";
    }

    static long statics(MemorySegment s) {
        long sum = 0;
        for (int i = 0; i < 100; i++) {
            shared[1] = i;
            s.setAtIndex(INT, 1, i + 1);
            sum += shared[1];
            sum += shared[2];
            s.setAtIndex(INT, 2, i);
            sum += shared[2];
        }
        return sum;
    }

    static long field(ForeignArraysOptimizer it) {
        var s = MemorySegment.ofArray(it.held);
        long sum = 0;
        for (int i = 0; i < 100; i++) {
            sum += it.held[2];
            s.setAtIndex(INT, 2, i);
            sum = sum * 3 + it.held[2];
        }
        return sum;
    }

    static long bytes(byte[] a) {
        var s = MemorySegment.ofArray(a);
        long sum = 0;
        for (int i = 0; i < 50; i++) {
            sum = sum * 31 + a[1];
            s.set(BYTE, 1, (byte) i);
            sum = sum * 31 + a[1];
            sum = sum * 31 + a[5];
            s.set(INT_UNALIGNED, 3, i * 0x01010101 + 1);
            sum = sum * 31 + a[5];
            s.set(BOOLEAN, 7, i % 2 == 0);
            sum = sum * 31 + a[7];
        }
        return sum;
    }

    static long chars(char[] a) {
        var s = MemorySegment.ofArray(a);
        long sum = 0;
        for (int i = 0; i < 50; i++) {
            sum = sum * 31 + a[2];
            s.setAtIndex(CHAR, 2, (char) (i + 40000));
            sum = sum * 31 + a[2];
        }
        return sum;
    }

    static long shorts(short[] a) {
        var s = MemorySegment.ofArray(a);
        long sum = 0;
        for (int i = 0; i < 50; i++) {
            sum = sum * 31 + a[2];
            s.setAtIndex(SHORT, 2, (short) (i - 40000));
            sum = sum * 31 + a[2];
        }
        return sum;
    }

    static long floats(float[] a) {
        var s = MemorySegment.ofArray(a);
        long sum = 0;
        for (int i = 0; i < 50; i++) {
            sum = sum * 31 + Float.floatToIntBits(a[2]);
            s.setAtIndex(FLOAT, 2, i * 1.5f);
            sum = sum * 31 + Float.floatToIntBits(a[2]);
            s.setAtIndex(INT, 2, i);
            sum = sum * 31 + Float.floatToIntBits(a[2]);
        }
        return sum;
    }

    static long longs(long[] a) {
        var s = MemorySegment.ofArray(a);
        long sum = 0;
        for (int i = 0; i < 50; i++) {
            sum = sum * 31 + a[2];
            s.setAtIndex(LONG, 2, i * 0x100000001L);
            sum = sum * 31 + a[2];
            s.set(INT, 20, i);
            sum = sum * 31 + a[2];
        }
        return sum;
    }

    static long doubles(double[] a) {
        var s = MemorySegment.ofArray(a);
        long sum = 0;
        for (int i = 0; i < 50; i++) {
            sum = sum * 31 + Double.doubleToLongBits(a[2]);
            s.setAtIndex(DOUBLE, 2, i * 2.5);
            sum = sum * 31 + Double.doubleToLongBits(a[2]);
        }
        return sum;
    }

    /** One store that reaches native memory or an array, as the caller chooses. */
    static void store(MemorySegment s, int x) {
        s.set(INT, 0, x);
    }

    static long eitherKind() {
        try (var arena = Arena.ofConfined()) {
            var n = arena.allocate(INT);
            var a = new int[1];
            var s = MemorySegment.ofArray(a);
            long sum = 0;
            for (int i = 0; i < 100; i++) {
                var chosen = i % 2 == 0 ? s : n;
                int before = a[0];
                chosen.set(INT, 0, i);
                sum = sum * 31 + before + a[0] + n.get(INT, 0);
                store(chosen, i + 1);
                sum = sum * 31 + a[0];
            }
            return sum;
        }
    }

    /** A value read on both sides of a branch, one of which writes through the segment. */
    static long join(int[] a, boolean write) {
        var s = MemorySegment.ofArray(a);
        int before = a[0];
        if (write) {
            s.set(INT, 0, 11);
        }
        return before * 100L + a[0];
    }

    /** The bulk methods write through the runtime. */
    static long bulk(int[] a) {
        var s = MemorySegment.ofArray(a);
        long sum = 0;
        for (int i = 0; i < 50; i++) {
            sum = sum * 31 + a[1];
            s.fill((byte) i);
            sum = sum * 31 + a[1];
            MemorySegment.copy(new int[] {i, i + 1}, 0, s, INT, 0, 2);
            sum = sum * 31 + a[1];
            MemorySegment.copy(s, 0, s, 4, 4);
            sum = sum * 31 + a[1];
        }
        return sum;
    }

    static final MethodHandle MEMSET = Linker.nativeLinker().downcallHandle(
            Linker.nativeLinker().defaultLookup().find("memset").orElseThrow(),
            FunctionDescriptor.of(ADDRESS, ADDRESS, INT, LONG), Linker.Option.critical(true));

    /** C writes an element through the address a critical call gives it. */
    static long calledC(int[] a) throws Throwable {
        var s = MemorySegment.ofArray(a).asSlice(4);
        a[1] = 5;
        int before = a[1];
        var result = (MemorySegment) MEMSET.invokeExact(s, 1, 4L);
        return before * 1_000_000_000L + a[1];
    }

    static long calledInLoop(int[] a) throws Throwable {
        var s = MemorySegment.ofArray(a);
        long sum = a[1];
        for (int i = 1; i < 100; i++) {
            sum = sum * 31 + a[1];
            var result = (MemorySegment) MEMSET.invokeExact(s, i, 8L);
        }
        return sum + a[1];
    }
}
