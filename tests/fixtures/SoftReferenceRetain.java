import java.lang.ref.*;

public class SoftReferenceRetain {
    static class Entry extends SoftReference<Object> {
        final Object own = new Object();
        Entry(Object target) { super(target); }
    }
    static SoftReference<Entry> cache() {
        return new SoftReference<>(new Entry(new Object()));
    }
    public static void main(String[] args) {
        SoftReference<Entry> cache = cache();
        System.gc();
        Entry entry = cache.get();
        System.out.println(entry != null);
        System.out.println(entry != null && entry.get() != null);
        System.out.println(entry != null && entry.own.getClass() == Object.class);
        Reference.reachabilityFence(cache);
    }
}
