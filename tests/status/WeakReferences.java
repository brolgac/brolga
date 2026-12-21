import java.lang.ref.WeakReference;

/** Missing: weak, soft and phantom references, {@code ReferenceQueue} and {@code WeakHashMap}. */
public class WeakReferences {
    public static void main(String[] args) {
        WeakReference<String> ref = new WeakReference<>("value");
        System.out.println(ref.get());
    }
}
