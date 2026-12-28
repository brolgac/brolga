// Classes of the program's own that have the names a compiler gives lambda classes. The first
// is the name of this program's first lambda class, so the compiler must take another.
import java.util.*;

// Not final, with a field that changes, as another compiler's class file might be.
class ShapeLookalikes$$Lambda$0 implements Comparator<Integer> {
    Comparator<Integer> inner;
    ShapeLookalikes$$Lambda$0(Comparator<Integer> inner) { this.inner = inner; }
    public int compare(Integer a, Integer b) { return inner.compare(a, b); }
}

public class ShapeLookalikes {
    // As a class of retrolambda's: final, its one field final.
    static final class $$Lambda$1 implements Comparator<Integer> {
        private final Comparator<Integer> arg$1;
        $$Lambda$1(Comparator<Integer> arg$1) { this.arg$1 = arg$1; }
        public int compare(Integer a, Integer b) { return arg$1.compare(b, a); }
    }

    static void sort(Comparator<Integer> c) {
        Integer[] a = {3, 1, 4, 1, 5, 9, 2, 6};
        Arrays.sort(a, c);
        System.out.println(Arrays.toString(a));
    }

    public static void main(String[] args) {
        Comparator<Integer> byValue = (a, b) -> Integer.compare(a, b);
        ShapeLookalikes$$Lambda$0 own = new ShapeLookalikes$$Lambda$0(byValue);
        sort(own);
        sort(own.thenComparingInt(x -> x));
        own.inner = byValue.reversed();
        sort(own);
        sort(own.thenComparingInt(x -> x));
        sort(new $$Lambda$1(byValue));
        sort(new $$Lambda$1(own).thenComparing(byValue));
    }
}
