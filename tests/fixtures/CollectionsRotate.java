import java.util.*;

/** Collections.rotate: any distance, empty and huge lists, and lists that support only set. */
public class CollectionsRotate {
    /** A fixed-size sequential list over an array: its list iterator supports set and nothing else that modifies. */
    static final class SetOnly extends AbstractSequentialList<Integer> {
        private final Integer[] items;

        SetOnly(Integer... items) {
            this.items = items;
        }

        @Override
        public int size() {
            return items.length;
        }

        @Override
        public ListIterator<Integer> listIterator(int index) {
            return new ListIterator<>() {
                private int next = index;
                private int last = -1;

                @Override public boolean hasNext() { return next < items.length; }
                @Override public Integer next() { last = next; return items[next++]; }
                @Override public boolean hasPrevious() { return next > 0; }
                @Override public Integer previous() { last = --next; return items[next]; }
                @Override public int nextIndex() { return next; }
                @Override public int previousIndex() { return next - 1; }
                @Override public void remove() { throw new UnsupportedOperationException(); }
                @Override public void set(Integer e) { items[last] = e; }
                @Override public void add(Integer e) { throw new UnsupportedOperationException(); }
            };
        }
    }

    /** A read-only list of n copies of one value that never stores them. */
    static final class Huge extends AbstractList<String> {
        private final boolean randomAccess;

        Huge(boolean randomAccess) {
            this.randomAccess = randomAccess;
        }

        @Override public String get(int index) { return "x"; }
        @Override public int size() { return Integer.MAX_VALUE; }
        @Override public String toString() { return randomAccess ? "huge random access" : "huge"; }
    }

    static void run(String label, Runnable r) {
        try {
            r.run();
            System.out.println(label + ": ok");
        } catch (RuntimeException e) {
            System.out.println(label + ": " + e.getClass().getSimpleName());
        }
    }

    static List<Integer> upTo(int n, List<Integer> l) {
        for (int i = 0; i < n; i++) {
            l.add(i);
        }
        return l;
    }

    public static void main(String[] args) {
        for (int n = 0; n <= 5; n++) {
            StringBuilder line = new StringBuilder("n=" + n + ":");
            for (int d : new int[] {-7, -1, 0, 1, 2, 5, 13, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
                List<Integer> a = upTo(n, new ArrayList<>());
                List<Integer> l = upTo(n, new LinkedList<>());
                Collections.rotate(a, d);
                Collections.rotate(l, d);
                line.append(' ').append(a).append(a.equals(l) ? "" : "!=" + l);
            }
            System.out.println(line);
        }
        run("empty LinkedList", () -> Collections.rotate(new LinkedList<>(), 3));
        run("empty List.of", () -> Collections.rotate(List.of(), 3));
        run("Arrays.asList", () -> {
            List<Integer> l = Arrays.asList(1, 2, 3, 4);
            Collections.rotate(l, 1);
            System.out.print(l + " ");
        });
        run("set-only sequential list", () -> {
            SetOnly l = new SetOnly(1, 2, 3, 4, 5);
            Collections.rotate(l, 2);
            System.out.print(l + " ");
        });
        run("subList idiom", () -> {
            List<Integer> l = new LinkedList<>(List.of(0, 1, 2, 3, 4, 5));
            Collections.rotate(l.subList(1, 4), -1);
            System.out.print(l + " ");
        });
        run("List.of rotate 1", () -> Collections.rotate(List.of(1, 2), 1));
        run("unmodifiableList rotate 1", () -> Collections.rotate(Collections.unmodifiableList(new ArrayList<>(List.of(1, 2))), 1));
        for (boolean ra : new boolean[] {false, true}) {
            List<String> huge = ra ? new HugeRandomAccess() : new Huge(false);
            run(huge + " rotate 0", () -> Collections.rotate(huge, 0));
            run(huge + " rotate by its size", () -> Collections.rotate(huge, Integer.MAX_VALUE));
        }
        List<Integer> big = upTo(3_000, new ArrayList<>());
        Collections.rotate(big, 1_111);
        System.out.println("big ArrayList: " + big.get(0) + " " + big.get(1_111) + " " + big.get(2_999) + " " + big.hashCode());
        List<Integer> bigLinked = upTo(2_500, new LinkedList<>());
        Collections.rotate(bigLinked, -833);
        System.out.println("big LinkedList: " + bigLinked.get(0) + " " + bigLinked.get(1_667) + " " + bigLinked.get(2_499) + " " + bigLinked.hashCode());
    }

    static final class HugeRandomAccess extends AbstractList<String> implements RandomAccess {
        @Override public String get(int index) { return "x"; }
        @Override public int size() { return Integer.MAX_VALUE; }
        @Override public String toString() { return "huge random access"; }
    }
}
