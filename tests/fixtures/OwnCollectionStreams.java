import java.util.*;
import java.util.function.Supplier;
import java.util.stream.*;

/**
 * What a program's own collections are asked, and in which order, by stream() and spliterator():
 * iterator() and size(), a sorted set's comparator(), and a RandomAccess list's get.
 */
public class OwnCollectionStreams {
    static final int[] DATA = {1, 2, 3};
    static Iterator<Integer> it() {
        System.out.println("  iterator()");
        return new Iterator<>() {
            int i;
            public boolean hasNext() { return i < DATA.length; }
            public Integer next() { if (i == 0) System.out.println("  first next"); return DATA[i++]; }
        };
    }
    static int sz() { System.out.println("  size()"); return DATA.length; }

    static class Coll extends AbstractCollection<Integer> {
        public Iterator<Integer> iterator() { return it(); }
        public int size() { return sz(); }
    }
    static class ASet extends AbstractSet<Integer> {
        public Iterator<Integer> iterator() { return it(); }
        public int size() { return sz(); }
    }
    static class AList extends AbstractList<Integer> {
        public Integer get(int i) { System.out.println("  get " + i); return DATA[i]; }
        public int size() { return sz(); }
        public Iterator<Integer> iterator() { return it(); }
    }
    static class RList extends AList implements RandomAccess {}
    static class Plain extends AbstractList<Integer> {
        public Integer get(int i) { System.out.println("  get " + i); return DATA[i]; }
        public int size() { return sz(); }
    }
    static class Seq extends AbstractSequentialList<Integer> {
        public ListIterator<Integer> listIterator(int at) { System.out.println("  listIterator(" + at + ")"); return new ArrayList<>(List.of(1,2,3)).listIterator(at); }
        public int size() { return sz(); }
    }
    static class Que extends AbstractQueue<Integer> {
        public Iterator<Integer> iterator() { return it(); }
        public int size() { return sz(); }
        public boolean offer(Integer x) { return false; }
        public Integer poll() { return null; }
        public Integer peek() { return null; }
    }
    static class Sorted extends ASet implements SortedSet<Integer> {
        public Comparator<? super Integer> comparator() { System.out.println("  comparator()"); return null; }
        public SortedSet<Integer> subSet(Integer a, Integer b) { return null; }
        public SortedSet<Integer> headSet(Integer b) { return null; }
        public SortedSet<Integer> tailSet(Integer a) { return null; }
        public Integer first() { return 1; }
        public Integer last() { return 3; }
    }
    static class Direct implements Collection<Integer> {
        public int size() { return sz(); }
        public boolean isEmpty() { return false; }
        public boolean contains(Object o) { return false; }
        public Iterator<Integer> iterator() { return it(); }
        public Object[] toArray() { return null; }
        public <T> T[] toArray(T[] a) { return null; }
        public boolean add(Integer x) { return false; }
        public boolean remove(Object o) { return false; }
        public boolean containsAll(Collection<?> c) { return false; }
        public boolean addAll(Collection<? extends Integer> c) { return false; }
        public boolean removeAll(Collection<?> c) { return false; }
        public boolean retainAll(Collection<?> c) { return false; }
        public void clear() {}
    }
    static class Shrinking extends AbstractList<Integer> implements RandomAccess {
        final ArrayList<Integer> held = new ArrayList<>(List.of(1, 2, 3));
        public Integer get(int i) { System.out.println("  get " + i); return held.get(i); }
        public int size() { System.out.println("  size()"); return held.size(); }
        void change(boolean grow, boolean counted) {
            if (grow) {
                held.add(9);
            } else {
                held.remove(held.size() - 1);
            }
            if (counted) {
                modCount++;
            }
        }
    }

    /** A list that changes at its first element, noticed or not through modCount. */
    static void changing(boolean grow, boolean counted) {
        String name = (grow ? "grows" : "shrinks") + (counted ? " counted" : "");
        say(name + " remaining", () -> {
            var list = new Shrinking();
            list.spliterator().forEachRemaining(x -> { if (x == 1) list.change(grow, counted); });
            return "done";
        });
        say(name + " advance", () -> {
            var list = new Shrinking();
            var s = list.spliterator();
            while (s.tryAdvance(x -> { if (x == 1) list.change(grow, counted); })) {
            }
            return "done";
        });
        say(name + " stream", () -> {
            var list = new Shrinking();
            list.stream().forEach(x -> { if (x == 1) list.change(grow, counted); });
            return "done";
        });
    }

    static class Failing extends AbstractList<Integer> implements RandomAccess {
        final RuntimeException fails;
        Failing(RuntimeException fails) { this.fails = fails; }
        public Integer get(int i) {
            if (i == 1 && fails != null) {
                throw fails;
            }
            return i;
        }
        public int size() { return 3; }
    }

    /** What a RandomAccess list's get throws, as its spliterator and its stream pass it on. */
    static void failing() {
        for (RuntimeException f : new RuntimeException[] {new IndexOutOfBoundsException(),
                new ArrayIndexOutOfBoundsException(), new IllegalStateException()}) {
            System.out.println("== get throws " + f.getClass().getSimpleName());
            say("remaining", () -> { new Failing(f).spliterator().forEachRemaining(x -> {}); return "done"; });
            say("advance", () -> {
                var s = new Failing(f).spliterator();
                return s.tryAdvance(x -> {}) && s.tryAdvance(x -> {});
            });
            say("forEach", () -> { new Failing(f).stream().forEach(x -> {}); return "done"; });
            say("toList", () -> new Failing(f).stream().toList());
        }
        say("the action throws", () -> {
            new Failing(null).spliterator().forEachRemaining(x -> { throw new IndexOutOfBoundsException(); });
            return "done";
        });
    }

    /** When StreamSupport asks a sorted spliterator for its comparator. */
    static void comparatorAsked() {
        Supplier<Spliterator<Integer>> sorted = () -> new Spliterators.AbstractSpliterator<Integer>(0, Spliterator.SORTED) {
            public boolean tryAdvance(java.util.function.Consumer<? super Integer> action) { return false; }
            public Comparator<? super Integer> getComparator() { System.out.println("  getComparator"); return null; }
        };
        say("sorted spliterator", () -> {
            var stream = StreamSupport.stream(sorted.get(), false);
            System.out.println("  made");
            var again = stream.sorted();
            System.out.println("  sorted added");
            return again.toList();
        });
        // A comparator of the collection's is not one of a spliterator the program builds over it.
        var reversed = new TreeSet<Integer>(Comparator.reverseOrder());
        reversed.add(1);
        say("built over a sorted set",
                () -> Spliterators.spliterator(reversed, Spliterator.SORTED).getComparator());
        say("sorted supplier", () -> StreamSupport.stream(sorted, Spliterator.SORTED, false).toList());
    }

    static void say(String what, Supplier<Object> run) {
        System.out.println(what);
        try { System.out.println("  = " + run.get()); }
        catch (Exception e) { System.out.println("  threw " + e.getClass().getSimpleName()); }
    }
    static void ask(String name, Collection<Integer> c) {
        System.out.println("== " + name);
        say("stream", () -> { c.stream(); return "made"; });
        say("count", () -> c.stream().count());
        say("map count", () -> c.stream().map(x -> x).count());
        say("filter count", () -> c.stream().filter(x -> true).count());
        say("toList", () -> c.stream().toList());
        say("toArray", () -> c.stream().toArray().length);
        say("forEach", () -> { c.stream().forEach(x -> {}); return "done"; });
        say("findFirst", () -> c.stream().findFirst());
        say("limit", () -> c.stream().limit(1).toList());
        say("sorted count", () -> c.stream().sorted().count());
        say("iterator", () -> { c.stream().iterator(); return "made"; });
        say("iterator next", () -> c.stream().iterator().next());
        say("parallel count", () -> c.parallelStream().count());
        say("spliterator", () -> { c.spliterator(); return "made"; });
        say("flags", () -> c.spliterator().characteristics());
        say("size", () -> c.spliterator().estimateSize());
        say("tryAdvance", () -> c.spliterator().tryAdvance(x -> {}));
        say("remaining", () -> { c.spliterator().forEachRemaining(x -> {}); return "done"; });
        say("split", () -> { var s = c.spliterator(); var p = s.trySplit(); return (p == null ? "null" : p.characteristics() + " " + p.estimateSize()) + " / " + s.characteristics() + " " + s.estimateSize(); });
        say("stream spliterator", () -> { var s = c.stream().spliterator(); return s.characteristics() + " " + s.estimateSize(); });
    }
    public static void main(String[] args) {
        ask("collection", new Coll());
        ask("set", new ASet());
        ask("list", new AList());
        ask("random access list", new RList());
        ask("list by get", new Plain());
        ask("sequential list", new Seq());
        ask("queue", new Que());
        ask("sorted set", new Sorted());
        ask("direct", new Direct());
        for (boolean counted : new boolean[] {false, true}) {
            changing(false, counted);
            changing(true, counted);
        }
        comparatorAsked();
        failing();
    }
}
