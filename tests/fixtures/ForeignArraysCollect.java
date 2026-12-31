import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import static java.lang.foreign.ValueLayout.*;

// Arrays that only a segment reaches, across collections. Garbage of the same size is allocated
// between the accesses, so an array the collector freed would be overwritten.
public class ForeignArraysCollect {
    static final int SIZE = 64;
    static final int ROUNDS = 300;
    static Object kept;

    /** Allocates arrays like those under test and fills them. */
    static void churn(int round) {
        for (int i = 0; i < 20; i++) {
            var junk = new int[SIZE];
            for (int k = 0; k < SIZE; k++) junk[k] = -1 - k - round;
            kept = junk;
            var wide = new long[SIZE];
            wide[round % SIZE] = -1;
            kept = wide;
        }
    }

    static MemorySegment numbered() {
        var a = new int[SIZE];
        for (int i = 0; i < SIZE; i++) a[i] = i * 3;
        return MemorySegment.ofArray(a);
    }

    /** The segment stays in this function, so it need never be an object. */
    static long local() {
        var a = new int[SIZE];
        for (int i = 0; i < SIZE; i++) a[i] = i * 5;
        var s = MemorySegment.ofArray(a);
        long sum = 0;
        for (int round = 0; round < ROUNDS; round++) {
            sum += s.getAtIndex(JAVA_INT, round % SIZE);
            churn(round);
            s.setAtIndex(JAVA_INT, round % SIZE, s.getAtIndex(JAVA_INT, round % SIZE) + 1);
        }
        return sum;
    }

    /** Only reads, after the last use of anything but the address. */
    static long reads(MemorySegment s) {
        long sum = 0;
        for (int round = 0; round < ROUNDS; round++) {
            sum += s.getAtIndex(JAVA_INT, 7) + s.getAtIndex(JAVA_INT, 9);
            churn(round);
        }
        return sum;
    }

    /** A collection between the segment and its only access. */
    static long once(int round) {
        var s = numbered().asSlice(4).asReadOnly();
        churn(round);
        return s.get(JAVA_INT, 8);
    }

    static final class Holder {
        final MemorySegment segment = numbered();
    }

    static long held() {
        var holder = new Holder();
        long sum = 0;
        for (int round = 0; round < ROUNDS; round++) {
            sum += holder.segment.getAtIndex(JAVA_INT, round % SIZE);
            churn(round);
        }
        return sum;
    }

    static long bulk() {
        long sum = 0;
        for (int round = 0; round < 100; round++) {
            var s = numbered();
            var t = numbered();
            churn(round);
            t.asSlice(0, 16).fill((byte) 1);
            churn(round);
            sum += s.mismatch(t) + s.toArray(JAVA_INT)[5];
            s.copyFrom(t);
            churn(round);
            sum += s.get(JAVA_INT, 0) + s.getString(16).length() + s.heapBase().map(x -> ((int[]) x)[6]).orElse(0);
        }
        return sum;
    }

    static final MethodHandle MEMSET = Linker.nativeLinker().downcallHandle(
            Linker.nativeLinker().defaultLookup().find("memset").orElseThrow(),
            FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_LONG), Linker.Option.critical(true));

    static long calls() throws Throwable {
        long sum = 0;
        for (int round = 0; round < 100; round++) {
            var s = numbered().asSlice(8);
            churn(round);
            var result = (MemorySegment) MEMSET.invokeExact(s, 0, 4L);
            churn(round);
            sum += s.get(JAVA_INT, 0) + s.get(JAVA_INT, 4);
        }
        return sum;
    }

    public static void main(String[] args) throws Throwable {
        System.out.println("local " + local());
        System.out.println("reads " + reads(numbered()));
        long sum = 0;
        for (int round = 0; round < ROUNDS; round++) {
            sum += once(round);
        }
        System.out.println("once " + sum);
        System.out.println("held " + held());
        System.out.println("bulk " + bulk());
        System.out.println("calls " + calls());
    }
}
