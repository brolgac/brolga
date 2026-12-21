import java.util.*;

/** AbstractCollection.toArray when size() disagrees with the number of elements the iterator returns. */
public class AbstractCollectionToArray {
    static final class Lying extends AbstractCollection<String> {
        final int reported, actual;
        Lying(int reported, int actual) { this.reported = reported; this.actual = actual; }
        public int size() { return reported; }
        public Iterator<String> iterator() {
            return new Iterator<>() {
                int i;
                public boolean hasNext() { return i < actual; }
                public String next() {
                    if (i >= actual) throw new NoSuchElementException();
                    return "e" + i++;
                }
            };
        }
    }

    static String show(Object[] a) {
        return a.getClass().getComponentType().getSimpleName() + Arrays.toString(a);
    }

    public static void main(String[] args) {
        int[] counts = {0, 1, 2, 3, 5, 8};
        for (int reported : counts) {
            for (int actual : counts) {
                Lying c = new Lying(reported, actual);
                System.out.println(reported + "/" + actual + " toArray() " + show(c.toArray()));
                for (int len : new int[] {0, 1, 2, 3, 4, 6, 9}) {
                    String[] given = new String[len];
                    Arrays.fill(given, "x");
                    String[] r = c.toArray(given);
                    System.out.println(reported + "/" + actual + " toArray(String[" + len + "]) "
                            + (r == given ? "same " : "new ") + show(r) + (r == given ? "" : " given after " + show(given)));
                }
                Object[] g = c.toArray(String[]::new);
                System.out.println(reported + "/" + actual + " toArray(IntFunction) " + show(g));
            }
        }
    }
}
