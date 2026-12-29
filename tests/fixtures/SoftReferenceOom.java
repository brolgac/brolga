import java.lang.ref.*;

public class SoftReferenceOom {
    static SoftReference<byte[]> cached(ReferenceQueue<byte[]> queue) {
        return new SoftReference<>(new byte[1024 * 1024], queue);
    }
    public static void main(String[] args) {
        ReferenceQueue<byte[]> queue = new ReferenceQueue<>();
        SoftReference<byte[]> cache = cached(queue);
        boolean caught = false;
        try {
            byte[] impossible = new byte[64 * 1024 * 1024];
            System.out.println(impossible.length);
        } catch (OutOfMemoryError expected) {
            caught = true;
        }
        System.out.println(caught);
        System.out.println(cache.refersTo(null));
        System.out.println(cache.get() == null);
        Reference.reachabilityFence(cache);
    }
}
