import java.lang.ref.*;

public class SoftReferenceReclaim {
    static SoftReference<byte[]> cache() {
        return new SoftReference<>(new byte[24 * 1024 * 1024]);
    }
    public static void main(String[] args) {
        SoftReference<byte[]> cache = cache();
        byte[] needed = new byte[16 * 1024 * 1024];
        needed[needed.length - 1] = 7;
        System.out.println(needed[needed.length - 1]);
        System.out.println(cache.refersTo(null));
        Reference.reachabilityFence(cache);
        Reference.reachabilityFence(needed);
    }
}
