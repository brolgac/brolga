import java.lang.ref.*;

public class SoftReferenceLimit {
    static SoftReference<Object> cache() { return new SoftReference<>(new Object()); }

    public static void main(String[] args) {
        SoftReference<Object> array = cache();
        try {
            System.out.println(new int[Integer.MAX_VALUE].length);
        } catch (OutOfMemoryError expected) {
            System.out.println(array.refersTo(null));
        }
        SoftReference<Object> string = cache();
        try {
            System.out.println("ab".repeat(Integer.MAX_VALUE).length());
        } catch (OutOfMemoryError expected) {
            System.out.println(string.refersTo(null));
        }
        Reference.reachabilityFence(array);
        Reference.reachabilityFence(string);
    }
}
