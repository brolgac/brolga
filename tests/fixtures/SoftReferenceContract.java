import java.lang.ref.*;

public class SoftReferenceContract {
    static class Entry extends SoftReference<Object> {
        final Object own;
        Entry(Object value, ReferenceQueue<Object> queue, Object own) {
            super(value, queue);
            this.own = own;
        }
    }
    public static void main(String[] args) {
        Object value = new Object();
        Object own = new Object();
        ReferenceQueue<Object> queue = new ReferenceQueue<>();
        Entry entry = new Entry(value, queue, own);
        SoftReference<Object> plain = new SoftReference<>(value);
        SoftReference<Object> nullable = new SoftReference<>(null, null);
        System.gc();
        System.out.println(entry.get() == value);
        System.out.println(entry.refersTo(value));
        System.out.println(entry.own == own);
        System.out.println(plain.get() == value);
        System.out.println(nullable.refersTo(null));
        entry.clear();
        System.out.println(entry.get() == null);
        System.out.println(queue.poll() == null);
        System.out.println(entry.enqueue());
        System.out.println(queue.poll() == entry);
        System.out.println(!entry.enqueue());
        plain.enqueue();
        System.out.println(plain.refersTo(null));
        System.out.println(SoftReference.class.getTypeParameters().length);
        System.out.println(Entry.class.getGenericSuperclass().getTypeName());
        Reference.reachabilityFence(value);
        Reference.reachabilityFence(own);
    }
}
