import java.util.*;

/**
 * Collections' list algorithms on virtual lists longer than 2^30, where an index sum can pass
 * Integer.MAX_VALUE, and the element test and access order of the sub-list searches.
 */
public class CollectionsLongLists {
    static final int N = (1 << 30) + 1;

    static final class Stop extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Stop() {
            super(null, null, false, false);
        }
    }

    /** Element i is i. Each index is checked, and set ends the run after `limit` calls. */
    static class LongList extends AbstractList<Integer> {
        int limit = 1000;
        int sets;

        @Override public int size() { return N; }

        @Override public Integer get(int i) {
            if (i < 0 || i >= N) throw new IllegalStateException("get at " + i);
            return i;
        }

        @Override public Integer set(int i, Integer v) {
            if (i < 0 || i >= N) throw new IllegalStateException("set at " + i);
            if (++sets >= limit) throw new Stop();
            return i;
        }
    }

    static final class LongRandomAccess extends LongList implements RandomAccess {}

    /** A short list without random access that records whether it was reached through an iterator. */
    static final class ShortList extends AbstractList<Integer> {
        final int n;
        boolean iterated;

        ShortList(int n) { this.n = n; }

        @Override public int size() { return n; }
        @Override public Integer get(int i) { return i; }
        @Override public ListIterator<Integer> listIterator(int i) { iterated = true; return super.listIterator(i); }
        @Override public ListIterator<Integer> listIterator() { iterated = true; return super.listIterator(); }
        @Override public Iterator<Integer> iterator() { iterated = true; return super.iterator(); }
    }

    interface Body {
        Object run();
    }

    static void show(String name, Body b) {
        try {
            System.out.println(name + ": " + b.run());
        } catch (Stop s) {
            System.out.println(name + ": stopped");
        } catch (RuntimeException e) {
            System.out.println(name + ": " + e.getClass().getName() + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        for (int d : new int[] {1, -1, 1 << 30, (1 << 30) - 1, N - 1, Integer.MIN_VALUE}) {
            show("rotate random access " + d, () -> { Collections.rotate(new LongRandomAccess(), d); return "done"; });
            show("rotate sequential " + d, () -> { Collections.rotate(new LongList(), d); return "done"; });
        }
        show("reverse", () -> { Collections.reverse(new LongRandomAccess()); return "done"; });
        show("fill", () -> { Collections.fill(new LongRandomAccess(), 3); return "done"; });
        show("copy", () -> { Collections.copy(new LongRandomAccess(), new LongRandomAccess()); return "done"; });
        for (int key : new int[] {N - 1, N, Integer.MAX_VALUE, -5}) {
            show("binarySearch " + key, () -> Collections.binarySearch(new LongRandomAccess(), key));
        }

        show("swap ends", () -> { Collections.swap(new LongRandomAccess(), 0, N - 1); return "done"; });
        show("swap second past end", () -> { Collections.swap(new LongRandomAccess(), N - 1, N); return "done"; });
        show("swap first past end", () -> { Collections.swap(new LongRandomAccess(), N, 0); return "done"; });
        show("swap second negative", () -> { Collections.swap(new LongRandomAccess(), 0, -1); return "done"; });

        show("indexOfSubList early", () -> Collections.indexOfSubList(new LongRandomAccess(), List.of(5, 6, 7)));
        show("indexOfSubList sequential early", () -> Collections.indexOfSubList(new LongList(), List.of(5, 6, 7)));
        show("lastIndexOfSubList late", () -> Collections.lastIndexOfSubList(new LongRandomAccess(), List.of(N - 3, N - 2)));
        show("lastIndexOfSubList sequential late", () -> Collections.lastIndexOfSubList(new LongList(), List.of(N - 3, N - 2)));
        show("indexOfSubList empty target", () -> Collections.indexOfSubList(new LongRandomAccess(), List.of()));
        show("lastIndexOfSubList empty target", () -> Collections.lastIndexOfSubList(new LongRandomAccess(), List.of()));

        List<Object> withNull = Arrays.asList(1, null, 2, null);
        show("indexOfSubList null in target", () -> Collections.indexOfSubList(withNull, Arrays.asList(null, 2)));
        show("lastIndexOfSubList null in target", () -> Collections.lastIndexOfSubList(withNull, Arrays.asList((Object) null)));
        show("indexOfSubList sequential null in target", () -> Collections.indexOfSubList(new LinkedList<>(withNull), Arrays.asList(null, 2)));
        show("indexOfSubList missing", () -> Collections.indexOfSubList(withNull, List.of(3)));

        List<String> calls = new ArrayList<>();
        class Probe {
            final String side;
            Probe(String side) { this.side = side; }
            @Override public boolean equals(Object o) { calls.add(side); return o instanceof Probe; }
            @Override public int hashCode() { return 0; }
        }
        show("equals asked of", () -> { calls.clear(); Collections.indexOfSubList(List.of(new Probe("source")), List.of(new Probe("target"))); return calls; });
        show("equals asked of, null source", () -> { calls.clear(); return Collections.indexOfSubList(Arrays.asList(null, new Probe("source")), List.of(new Probe("target"))) + " " + calls; });
        show("equals asked of, last", () -> { calls.clear(); return Collections.lastIndexOfSubList(Arrays.asList(new Probe("source"), null), List.of(new Probe("target"))) + " " + calls; });

        for (int n : new int[] {2, 34, 35}) {
            ShortList a = new ShortList(n);
            Collections.indexOfSubList(a, List.of(-1, -2));
            ShortList b = new ShortList(n);
            Collections.lastIndexOfSubList(b, List.of(-1, -2));
            System.out.println("sequential size " + n + " iterated: " + a.iterated + " " + b.iterated);
        }
    }
}
