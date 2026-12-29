import java.lang.foreign.Arena;
import java.lang.ref.*;

public class SoftReferenceRaise {
    static class Failure extends OutOfMemoryError { }
    static final Object LOCK = new Object();
    static SoftReference<Object> cache() { return new SoftReference<>(new Object()); }

    /** The error is thrown again at the end of each block it leaves. */
    static void fail(int depth) {
        if (depth == 0) {
            throw new Failure();
        }
        synchronized (LOCK) {
            try {
                fail(depth - 1);
            } finally {
                System.out.println("leaving " + depth);
            }
        }
    }

    public static void main(String[] args) {
        SoftReference<Object> explicit = cache();
        try {
            fail(3);
        } catch (OutOfMemoryError expected) {
            System.out.println(explicit.refersTo(null));
        }
        SoftReference<Object> library = cache();
        try (Arena arena = Arena.ofConfined()) {
            try {
                arena.allocate(Long.MAX_VALUE);
            } catch (OutOfMemoryError expected) {
                System.out.println(library.refersTo(null));
            }
        }
        Reference.reachabilityFence(explicit);
        Reference.reachabilityFence(library);
    }
}
