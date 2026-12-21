import java.util.ArrayDeque;
import java.util.AbstractCollection;
import java.util.AbstractList;
import java.util.AbstractMap;
import java.util.AbstractQueue;
import java.util.AbstractSequentialList;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Hashtable;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.NavigableMap;
import java.util.PriorityQueue;
import java.util.Properties;
import java.util.RandomAccess;
import java.util.Set;
import java.util.SortedSet;
import java.util.Spliterator;
import java.util.Stack;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.Vector;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * What each collection's spliterator() and stream() report, and how the spliterator splits. For
 * each collection of several sizes it prints estimateSize, getExactSizeIfKnown, the
 * characteristics (D distinct, S sorted, O ordered, Z sized, N non-null, I immutable, C concurrent,
 * U subsized), the comparator, whether stream().count() ran a peek, and the tree trySplit makes
 * until it returns null. Each leaf shows how many elements it held and a hash of them in order.
 *
 * <p>Set.of and Map.of change their order from run to run, so their leaves have no hash. The split
 * sizes of tree maps and sets, IdentityHashMap, ConcurrentHashMap and Properties follow node and
 * table layouts that no documentation fixes, so for those only the check that the parts cover the
 * collection is printed.
 */
public class CollectionSpliterators {
    /** What to print of the split tree. */
    enum Splits { ELEMENTS, SIZES, COVERAGE }

    static String flags(int c) {
        int[] bits = {Spliterator.DISTINCT, Spliterator.SORTED, Spliterator.ORDERED, Spliterator.SIZED,
            Spliterator.NONNULL, Spliterator.IMMUTABLE, Spliterator.CONCURRENT, Spliterator.SUBSIZED};
        String letters = "DSOZNICU";
        String out = "";
        for (int i = 0; i < bits.length; i++) {
            if ((c & bits[i]) != 0) {
                out += letters.charAt(i);
            }
        }
        return out.isEmpty() ? "-" : out;
    }

    static String est(Spliterator<?> s) {
        long e = s.estimateSize();
        return (e == Long.MAX_VALUE ? "max" : "" + e) + "/" + s.getExactSizeIfKnown() + "/" + flags(s.characteristics());
    }

    static <T> String tree(Spliterator<T> s, int depth, Splits splits, List<Object> seen) {
        String head = est(s);
        Spliterator<T> left = depth == 0 ? null : s.trySplit();
        if (left == null) {
            int[] n = {0, 0};
            s.forEachRemaining(x -> {
                n[0]++;
                n[1] = n[1] * 31 + x.toString().hashCode();
                seen.add(x);
            });
            return head + "=" + n[0] + (splits == Splits.ELEMENTS && n[0] > 0 ? "#" + n[1] : "");
        }
        String first = tree(left, depth - 1, splits, seen);
        return head + "(" + first + " " + tree(s, depth - 1, splits, seen) + ")";
    }

    @SuppressWarnings("unchecked")
    static String comparator(Spliterator<?> s) {
        Comparator<Object> c;
        try {
            c = (Comparator<Object>) s.getComparator();
        } catch (IllegalStateException e) {
            return "none";
        }
        if (c == null) {
            return "natural";
        }
        try {
            return "by " + Integer.signum(c.compare(1, 2));
        } catch (ClassCastException e) {
            return "entries by " + Integer.signum(c.compare(Map.entry(1, 5), Map.entry(2, 3)));
        }
    }

    static String covers(Collection<?> c, List<Object> seen) {
        List<String> expected = new ArrayList<>();
        for (Object x : c) {
            expected.add(String.valueOf(x));
        }
        List<String> actual = new ArrayList<>();
        for (Object x : seen) {
            actual.add(String.valueOf(x));
        }
        Collections.sort(expected);
        Collections.sort(actual);
        return expected.equals(actual) ? "covered " + seen.size() : "NOT COVERED " + actual.size();
    }

    static void show(String label, IntFunction<Collection<?>> make) {
        show(label, Splits.ELEMENTS, make);
    }

    /** Past the first batch an iterator-based spliterator splits off. */
    static final int LARGE = 1100;

    /** One source of each way of splitting, to keep a run with a collection on every allocation short. */
    static final Set<String> BATCHED = Set.of("ArrayList", "LinkedList", "LinkedList.reversed", "ArrayList.reversed",
            "ArrayDeque", "PriorityQueue", "HashSet", "LinkedHashSet", "HashMap.values");

    static void show(String label, Splits splits, IntFunction<Collection<?>> make) {
        for (int n : new int[] {0, 1, 2, 10, LARGE}) {
            if (n == LARGE && !BATCHED.contains(label)) {
                continue;
            }
            Collection<?> c = make.apply(n);
            if (c == null) {
                continue;
            }
            Spliterator<?> s = c.spliterator();
            String comparator = comparator(s);
            String top = est(s);
            Spliterator<?> stream = c.stream().spliterator();
            int[] peeked = {0};
            long count = c.stream().peek(x -> peeked[0]++).count();
            System.out.println(label + " " + n + " | " + top + " cmp " + comparator + " | stream " + est(stream)
                    + " cmp " + comparator(stream) + " | peeked " + peeked[0] + "/" + count + " " + c.stream().toArray().length
                    + " " + c.stream().toList().size());
            List<Object> seen = new ArrayList<>();
            String tree = tree(c.spliterator(), n > 10 ? 3 : 20, splits, seen);
            if (splits != Splits.COVERAGE) {
                System.out.println("  split " + tree);
            }
            System.out.println("  " + covers(c, seen));
        }
    }

    static <C extends Collection<Integer>> C fill(C c, int n) {
        for (int i = 0; i < n; i++) c.add(i);
        return c;
    }

    static <M extends Map<Integer, Integer>> M fillMap(M m, int n) {
        for (int i = 0; i < n; i++) m.put(i, i);
        return m;
    }

    static void maps(String label, IntFunction<Map<?, ?>> make) {
        maps(label, Splits.ELEMENTS, Splits.ELEMENTS, Splits.ELEMENTS, make);
    }

    static void maps(String label, Splits splits, IntFunction<Map<?, ?>> make) {
        maps(label, splits, splits, splits, make);
    }

    static void maps(String label, Splits keys, Splits values, Splits entries, IntFunction<Map<?, ?>> make) {
        show(label + ".keys", keys, n -> make.apply(n) == null ? null : make.apply(n).keySet());
        show(label + ".values", values, n -> make.apply(n) == null ? null : make.apply(n).values());
        show(label + ".entries", entries, n -> make.apply(n) == null ? null : make.apply(n).entrySet());
    }

    enum E { A, B, C, D, F, G, H, I, J, K }

    static Integer[] boxes(int n) {
        Integer[] a = new Integer[n];
        for (int i = 0; i < n; i++) a[i] = i;
        return a;
    }

    static class UserList extends AbstractList<Integer> {
        final int n;
        UserList(int n) { this.n = n; }
        public Integer get(int i) { return i; }
        public int size() { return n; }
    }

    static class UserSeqList extends AbstractSequentialList<Integer> {
        final List<Integer> base;
        UserSeqList(int n) { base = fill(new ArrayList<>(), n); }
        public ListIterator<Integer> listIterator(int i) { return base.listIterator(i); }
        public int size() { return base.size(); }
    }

    static class UserSet extends AbstractSet<Integer> {
        final List<Integer> base;
        UserSet(int n) { base = fill(new ArrayList<>(), n); }
        public Iterator<Integer> iterator() { return base.iterator(); }
        public int size() { return base.size(); }
    }

    static class UserCollection extends AbstractCollection<Integer> {
        final List<Integer> base;
        UserCollection(int n) { base = fill(new ArrayList<>(), n); }
        public Iterator<Integer> iterator() { return base.iterator(); }
        public int size() { return base.size(); }
    }

    static class UserQueue extends AbstractQueue<Integer> {
        final List<Integer> base;
        UserQueue(int n) { base = fill(new ArrayList<>(), n); }
        public Iterator<Integer> iterator() { return base.iterator(); }
        public int size() { return base.size(); }
        public boolean offer(Integer x) { return base.add(x); }
        public Integer poll() { return base.isEmpty() ? null : base.remove(0); }
        public Integer peek() { return base.isEmpty() ? null : base.get(0); }
    }

    static class UserMap extends AbstractMap<Integer, Integer> {
        final LinkedHashSet<Map.Entry<Integer, Integer>> entries = new LinkedHashSet<>();
        UserMap(int n) { for (int i = 0; i < n; i++) entries.add(new AbstractMap.SimpleEntry<>(i, i)); }
        public Set<Map.Entry<Integer, Integer>> entrySet() { return entries; }
    }

    static class UserRandomList extends UserList implements RandomAccess {
        UserRandomList(int n) {
            super(n);
        }
    }

    static class UserSortedSet extends AbstractSet<Integer> implements SortedSet<Integer> {
        private final TreeSet<Integer> base = new TreeSet<>(Comparator.reverseOrder());

        UserSortedSet(int n) {
            fill(base, n);
        }

        public Iterator<Integer> iterator() {
            return base.iterator();
        }

        public int size() {
            return base.size();
        }

        public Comparator<? super Integer> comparator() {
            return base.comparator();
        }

        public SortedSet<Integer> subSet(Integer from, Integer to) {
            return base.subSet(from, to);
        }

        public SortedSet<Integer> headSet(Integer to) {
            return base.headSet(to);
        }

        public SortedSet<Integer> tailSet(Integer from) {
            return base.tailSet(from);
        }

        public Integer first() {
            return base.first();
        }

        public Integer last() {
            return base.last();
        }
    }

    static void view(String label, Collection<?> c) {
        Spliterator<?> s = c.spliterator();
        System.out.println(label + " | " + est(s) + " cmp " + comparator(s) + " | stream " + est(c.stream().spliterator())
                + " | " + c.stream().count() + " " + c.stream().toArray().length);
    }

    public static void main(String[] args) {
        Comparator<Integer> reverse = Comparator.reverseOrder();
        show("ArrayList", n -> fill(new ArrayList<>(), n));
        show("ArrayList.sub", n -> fill(new ArrayList<>(), n + 2).subList(1, n + 1));
        show("ArrayList.reversed", n -> fill(new ArrayList<>(), n).reversed());
        show("LinkedList", n -> fill(new LinkedList<>(), n));
        show("LinkedList.sub", n -> fill(new LinkedList<>(), n + 2).subList(1, n + 1));
        show("LinkedList.reversed", n -> fill(new LinkedList<>(), n).reversed());
        show("ArrayDeque", n -> fill(new ArrayDeque<>(), n));
        show("ArrayDeque.wrapped", n -> {
            ArrayDeque<Integer> d = new ArrayDeque<>();
            for (int i = n - 1; i >= 0; i--) d.addFirst(i);
            return d;
        });
        show("ArrayDeque.reversed", n -> fill(new ArrayDeque<>(), n).reversed());
        show("Vector", n -> fill(new Vector<>(), n));
        show("Vector.sub", n -> fill(new Vector<>(), n + 2).subList(1, n + 1));
        show("Stack", n -> fill(new Stack<>(), n));
        show("PriorityQueue", n -> fill(new PriorityQueue<>(), n));
        show("PriorityQueue.cmp", n -> fill(new PriorityQueue<>(reverse), n));
        show("HashSet", n -> fill(new HashSet<>(), n));
        show("LinkedHashSet", n -> fill(new LinkedHashSet<>(), n));
        show("LinkedHashSet.reversed", n -> fill(new LinkedHashSet<>(), n).reversed());
        show("TreeSet", Splits.COVERAGE, n -> fill(new TreeSet<>(), n));
        show("TreeSet.cmp", Splits.COVERAGE, n -> fill(new TreeSet<>(reverse), n));
        show("TreeSet.head", n -> fill(new TreeSet<>(), n + 2).headSet(n));
        show("TreeSet.tail", n -> fill(new TreeSet<>(), n + 2).tailSet(2));
        show("TreeSet.sub", n -> fill(new TreeSet<>(), n + 2).subSet(1, n + 1));
        show("TreeSet.descending", Splits.COVERAGE, n -> fill(new TreeSet<>(), n).descendingSet());
        show("TreeSet.reversed", Splits.COVERAGE, n -> fill(new TreeSet<>(), n).reversed());
        show("EnumSet", n -> {
            if (n > 10) return null;
            EnumSet<E> s = EnumSet.noneOf(E.class);
            for (int i = 0; i < n; i++) s.add(E.values()[i]);
            return s;
        });
        maps("HashMap", n -> fillMap(new HashMap<>(), n));
        maps("LinkedHashMap", n -> fillMap(new LinkedHashMap<>(), n));
        maps("LinkedHashMap.reversed", n -> fillMap(new LinkedHashMap<>(), n).reversed());
        maps("TreeMap", Splits.COVERAGE, n -> fillMap(new TreeMap<>(), n));
        maps("TreeMap.cmp", Splits.COVERAGE, n -> fillMap(new TreeMap<>(reverse), n));
        maps("TreeMap.head", n -> fillMap(new TreeMap<>(), n + 2).headMap(n));
        maps("TreeMap.descending", Splits.COVERAGE, Splits.ELEMENTS, Splits.ELEMENTS, n -> fillMap(new TreeMap<>(), n).descendingMap());
        show("TreeMap.navigableKeySet", Splits.COVERAGE, n -> fillMap(new TreeMap<>(), n).navigableKeySet());
        show("TreeMap.descendingKeySet", Splits.COVERAGE, n -> fillMap(new TreeMap<>(), n).descendingKeySet());
        show("TreeMap.seqKeys", Splits.COVERAGE, n -> fillMap(new TreeMap<>(), n).sequencedKeySet());
        show("TreeMap.seqValues", Splits.COVERAGE, n -> fillMap(new TreeMap<>(), n).sequencedValues());
        show("TreeMap.seqEntries", Splits.COVERAGE, n -> fillMap(new TreeMap<>(), n).sequencedEntrySet());
        show("LinkedHashMap.seqKeys", n -> fillMap(new LinkedHashMap<>(), n).sequencedKeySet());
        show("LinkedHashMap.seqValues", n -> fillMap(new LinkedHashMap<>(), n).sequencedValues());
        show("LinkedHashMap.seqEntries", n -> fillMap(new LinkedHashMap<>(), n).sequencedEntrySet());
        maps("Hashtable", n -> fillMap(new Hashtable<>(), n));
        maps("IdentityHashMap", Splits.COVERAGE, n -> fillMap(new IdentityHashMap<>(), n));
        maps("EnumMap", n -> {
            if (n > 10) return null;
            EnumMap<E, Integer> m = new EnumMap<>(E.class);
            for (int i = 0; i < n; i++) m.put(E.values()[i], i);
            return m;
        });
        maps("ConcurrentHashMap", Splits.COVERAGE, n -> fillMap(new ConcurrentHashMap<>(), n));
        show("ConcurrentHashMap.newKeySet", Splits.COVERAGE, n -> fill(ConcurrentHashMap.newKeySet(), n));
        maps("UserMap", UserMap::new);
        show("Properties.names", Splits.COVERAGE, n -> {
            Properties p = new Properties();
            for (int i = 0; i < n; i++) p.setProperty("k" + i, "v");
            return p.stringPropertyNames();
        });
        show("List.of", n -> List.of((Object[]) boxes(n)));
        show("List.of(a)", n -> n == 1 ? List.of(0) : n == 2 ? List.of(0, 1) : null);
        show("List.of.sub", n -> List.of((Object[]) boxes(n + 2)).subList(1, n + 1));
        show("List.of.reversed", n -> List.of((Object[]) boxes(n)).reversed());
        show("toList", n -> java.util.stream.IntStream.range(0, n).boxed().toList());
        show("Set.of", Splits.SIZES, n -> Set.of((Object[]) boxes(n)));
        show("Set.of(a)", Splits.SIZES, n -> n == 1 ? Set.of(0) : n == 2 ? Set.of(0, 1) : null);
        maps("Map.of", Splits.SIZES, n -> Map.copyOf(fillMap(new HashMap<>(), n)));
        maps("Map.of(a)", Splits.SIZES, n -> n == 1 ? Map.of(0, 0) : n == 2 ? Map.of(0, 0, 1, 1) : null);
        show("asList", n -> Arrays.asList(boxes(n)));
        show("asList.sub", n -> Arrays.asList(boxes(n + 2)).subList(1, n + 1));
        show("emptyList", n -> n == 0 ? Collections.emptyList() : null);
        show("emptySet", n -> n == 0 ? Collections.emptySet() : null);
        maps("emptyMap", n -> n == 0 ? Collections.emptyMap() : null);
        show("singletonList", n -> n == 1 ? Collections.singletonList(0) : null);
        show("singleton", n -> n == 1 ? Collections.singleton(0) : null);
        maps("singletonMap", n -> n == 1 ? Collections.singletonMap(0, 0) : null);
        show("nCopies", n -> Collections.nCopies(n, 0));
        show("unmodifiableCollection.list", n -> Collections.unmodifiableCollection(fill(new ArrayList<>(), n)));
        show("unmodifiableCollection.hash", n -> Collections.unmodifiableCollection(fill(new HashSet<>(), n)));
        show("unmodifiableList", n -> Collections.unmodifiableList(fill(new ArrayList<>(), n)));
        show("unmodifiableList.linked", n -> Collections.unmodifiableList(fill(new LinkedList<>(), n)));
        show("unmodifiableSet", n -> Collections.unmodifiableSet(fill(new HashSet<>(), n)));
        show("unmodifiableSet.view", n -> Collections.unmodifiableSet(fill(new TreeSet<>(), n + 2).headSet(n)));
        show("unmodifiableSortedSet", Splits.COVERAGE, n -> Collections.unmodifiableSortedSet(fill(new TreeSet<>(), n)));
        show("unmodifiableSortedSet.view", n -> Collections.unmodifiableSortedSet(fill(new TreeSet<>(), n + 2).headSet(n)));
        maps("unmodifiableMap", n -> Collections.unmodifiableMap(fillMap(new HashMap<>(), n)));
        maps("unmodifiableMap.view", n -> Collections.unmodifiableMap(fillMap(new TreeMap<>(), n + 2).headMap(n)));
        maps("unmodifiableSortedMap", Splits.COVERAGE, n -> Collections.unmodifiableSortedMap(fillMap(new TreeMap<>(), n)));
        maps("unmodifiableSequencedMap", n -> Collections.unmodifiableSequencedMap(fillMap(new LinkedHashMap<>(), n)));
        show("synchronizedCollection", n -> Collections.synchronizedCollection(fill(new ArrayList<>(), n)));
        show("synchronizedList", n -> Collections.synchronizedList(fill(new ArrayList<>(), n)));
        show("synchronizedSet", n -> Collections.synchronizedSet(fill(new HashSet<>(), n)));
        maps("synchronizedMap", n -> Collections.synchronizedMap(fillMap(new HashMap<>(), n)));
        maps("synchronizedMap.view", n -> Collections.synchronizedMap(fillMap(new TreeMap<>(), n + 2).headMap(n)));
        show("checkedCollection", n -> Collections.checkedCollection(fill(new ArrayList<>(), n), Integer.class));
        show("checkedList", n -> Collections.checkedList(fill(new ArrayList<>(), n), Integer.class));
        show("checkedSet", n -> Collections.checkedSet(fill(new HashSet<>(), n), Integer.class));
        show("checkedSet.view", n -> Collections.checkedSet(fill(new TreeSet<>(), n + 2).headSet(n), Integer.class));
        maps("checkedMap", n -> Collections.checkedMap(fillMap(new HashMap<>(), n), Integer.class, Integer.class));
        show("newSetFromMap.hash", n -> fill(Collections.newSetFromMap(new HashMap<>()), n));
        show("newSetFromMap.tree", Splits.COVERAGE, n -> fill(Collections.newSetFromMap(new TreeMap<>()), n));
        show("UserList", UserList::new);
        show("UserList.sub", n -> new UserList(n + 2).subList(1, n + 1));
        show("UserSeqList", UserSeqList::new);
        show("UserSet", UserSet::new);
        show("UserCollection", UserCollection::new);
        show("UserQueue", UserQueue::new);
        show("UserRandomList", UserRandomList::new);
        show("UserSortedSet", UserSortedSet::new);
        show("ofCollectors", n -> IntStream.range(0, n).boxed().collect(Collectors.toUnmodifiableList()));
        show("LinkedHashMap.seqKeys.reversed", n -> fillMap(new LinkedHashMap<>(), n).sequencedKeySet().reversed());
        TreeMap<Integer, Integer> tree = fillMap(new TreeMap<>(), 8);
        view("descending twice keys", tree.descendingMap().descendingMap().keySet());
        view("descending twice values", tree.descendingMap().descendingMap().values());
        view("descending twice entries", tree.descendingMap().descendingMap().entrySet());
        view("descending head", tree.descendingMap().headMap(3, true).keySet());
        view("head descending", tree.headMap(3, true).descendingMap().keySet());
        view("head descending set", tree.headMap(3, true).descendingKeySet());
        view("keys descendingSet twice", tree.navigableKeySet().descendingSet().descendingSet());
        view("keys descendingSet head", tree.navigableKeySet().descendingSet().headSet(3));
        view("reversed values", tree.reversed().values());
        view("reversed entries", tree.reversed().entrySet());
        view("sequenced reversed keys", tree.sequencedKeySet().reversed());
        view("sequenced reversed twice", tree.sequencedKeySet().reversed().reversed());
        view("list.of sub one", List.of(1, 2, 3).subList(1, 2));
        view("list.of reversed one", List.of(1).reversed());
        view("copyOf one", List.copyOf(fill(new ArrayList<>(), 1)));
        view("set copyOf one", Set.copyOf(fill(new ArrayList<>(), 1)));
        view("map copyOf one entries", Map.copyOf(Map.of(1, 2)).entrySet());
        view("ofEntries one entries", Map.ofEntries(Map.entry(1, 2)).entrySet());
        view("toList one", Stream.of(1).toList());
        view("nCopies reversed", Collections.nCopies(5, 1).reversed());
        view("empty list reversed", Collections.emptyList().reversed());
        view("deque reversed twice", fill(new ArrayDeque<>(), 3).reversed().reversed());
        view("linked set reversed twice", fill(new LinkedHashSet<>(), 3).reversed().reversed());
        view("newSequencedSetFromMap", fill(Collections.newSequencedSetFromMap(new LinkedHashMap<>()), 3));
        view("newSetFromMap linked", fill(Collections.newSetFromMap(new LinkedHashMap<>()), 3));
        view("unmodifiable of synchronized", Collections.unmodifiableSet(Collections.synchronizedSet(fill(new HashSet<>(), 3))));
    }
}
