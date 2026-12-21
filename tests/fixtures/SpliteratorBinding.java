import java.util.AbstractList;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.RandomAccess;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.Vector;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * When a collection's spliterator binds, what it does when the collection changes under it, what it
 * reports part way through, and how the spliterators of the Spliterators factories split.
 *
 * <p>The documentation calls these spliterators late-binding and fail-fast. How many elements are
 * handed out before ConcurrentModificationException is printed only where the spliterator reads by
 * position or by table slot. Adding to an ArrayDeque during a traversal is left out, as the JVM
 * does not always notice it.
 */
public class SpliteratorBinding {
    static void late(String label, Collection<Integer> c, Consumer<Collection<Integer>> change) {
        Spliterator<Integer> s = c.spliterator();
        change.accept(c);
        List<Integer> seen = new ArrayList<>();
        try {
            s.forEachRemaining(seen::add);
            System.out.println(label + " binds late " + seen.size());
        } catch (RuntimeException e) {
            System.out.println(label + " binds early " + e.getClass().getSimpleName());
        }
    }

    static void during(String label, boolean counted, Supplier<Collection<Integer>> make,
            Consumer<Collection<Integer>> change) {
        for (int way = 0; way < 3; way++) {
            Collection<Integer> c = make.get();
            Spliterator<Integer> s = c.spliterator();
            int[] n = {0};
            String how = "";
            try {
                if (way == 0) {
                    how = "forEachRemaining";
                    s.forEachRemaining(x -> {
                        if (n[0]++ == 1) {
                            change.accept(c);
                        }
                    });
                } else if (way == 1) {
                    how = "tryAdvance";
                    while (s.tryAdvance(x -> {
                        if (n[0]++ == 1) {
                            change.accept(c);
                        }
                    })) {
                    }
                } else {
                    how = "after estimateSize";
                    s.estimateSize();
                    change.accept(c);
                    s.forEachRemaining(x -> n[0]++);
                }
                System.out.println(label + " " + how + " completed " + n[0]);
            } catch (RuntimeException e) {
                System.out.println(label + " " + how + " " + e.getClass().getSimpleName() + (counted ? " " + n[0] : ""));
            }
        }
    }

    static void changes(String label, boolean counted, Supplier<Collection<Integer>> make) {
        late(label, make.get(), c -> { });
        Collection<Integer> c = make.get();
        late(label + " after add", c, x -> x.add(9));
        during(label, counted, make, x -> x.add(9));
    }

    static <C extends Collection<Integer>> C fill(C c, int n) {
        for (int i = 0; i < n; i++) {
            c.add(i);
        }
        return c;
    }

    static class GrowingList extends AbstractList<Integer> implements RandomAccess {
        private int n = 4;

        public Integer get(int i) {
            return i;
        }

        public int size() {
            return n;
        }

        @Override
        public boolean add(Integer x) {
            n++;
            modCount++;
            return true;
        }
    }

    static class OwnGet extends ArrayList<Integer> {
        @Override
        public Integer get(int i) {
            return -1;
        }
    }

    static String est(Spliterator<?> s) {
        long e = s.estimateSize();
        return (e == Long.MAX_VALUE ? "max" : "" + e) + "/" + s.characteristics();
    }

    static String splits(Spliterator<?> s, int times) {
        String out = est(s);
        for (int i = 0; i < times; i++) {
            Spliterator<?> t = s.trySplit();
            if (t == null) {
                return out + " null";
            }
            out += " [" + est(t) + " | " + est(s) + "]";
        }
        return out;
    }

    static Iterator<Integer> upTo(int n) {
        return new Iterator<>() {
            private int i;

            public boolean hasNext() {
                return i < n;
            }

            public Integer next() {
                return i++;
            }
        };
    }

    static Spliterator<Integer> own(long estimate, int characteristics, int n) {
        Iterator<Integer> it = upTo(n);
        return new Spliterators.AbstractSpliterator<>(estimate, characteristics) {
            public boolean tryAdvance(Consumer<? super Integer> action) {
                if (!it.hasNext()) {
                    return false;
                }
                action.accept(it.next());
                return true;
            }
        };
    }

    static String rest(Spliterator<?> s) {
        List<Object> out = new ArrayList<>();
        s.forEachRemaining(out::add);
        return out.size() > 8 ? out.size() + " from " + out.get(0) : out.toString();
    }

    static void factories() {
        System.out.println("unknown " + splits(Spliterators.spliteratorUnknownSize(upTo(10000), Spliterator.ORDERED), 5));
        System.out.println("unknown small " + splits(Spliterators.spliteratorUnknownSize(upTo(10), 0), 3));
        System.out.println("unknown one " + splits(Spliterators.spliteratorUnknownSize(upTo(1), 0), 3));
        System.out.println("unknown empty " + splits(Spliterators.spliteratorUnknownSize(upTo(0), 0), 3));
        System.out.println("sized iterator " + splits(Spliterators.spliterator(upTo(10000), 10000, 0), 5));
        System.out.println("sized iterator one " + splits(Spliterators.spliterator(upTo(1), 1, 0), 2));
        System.out.println("sized iterator short " + splits(Spliterators.spliterator(upTo(10), 3, 0), 3));
        System.out.println("concurrent " + splits(Spliterators.spliterator(upTo(3000), 3000, Spliterator.CONCURRENT), 3));
        System.out.println("collection " + splits(Spliterators.spliterator(fill(new ArrayList<>(), 10000), 0), 5));
        System.out.println("abstract " + splits(own(10000, Spliterator.SIZED, 10000), 5));
        System.out.println("abstract unknown " + splits(own(Long.MAX_VALUE, 0, 10), 3));
        System.out.println("int unknown "
                + splits(Spliterators.spliteratorUnknownSize(IntStream.range(0, 3000).iterator(), Spliterator.SORTED), 4));
        System.out.println("int sized " + splits(Spliterators.spliterator(IntStream.range(0, 3000).iterator(), 3000, 0), 4));
        System.out.println("long sized "
                + splits(Spliterators.spliterator(IntStream.range(0, 3000).asLongStream().iterator(), 3000, 0), 4));
        System.out.println("double sized "
                + splits(Spliterators.spliterator(IntStream.range(0, 3000).asDoubleStream().iterator(), 3000, 0), 4));
        System.out.println("abstract int " + splits(new Spliterators.AbstractIntSpliterator(5, Spliterator.SIZED) {
            private int i;

            public boolean tryAdvance(java.util.function.IntConsumer action) {
                if (i == 5) {
                    return false;
                }
                action.accept(i++);
                return true;
            }
        }, 3));
        System.out.println("array " + splits(Spliterators.spliterator(new Object[11], 0), 5));
        System.out.println("arrays " + splits(Arrays.spliterator(new int[11]), 5));
        System.out.println("arrays long " + splits(Arrays.spliterator(new long[11], 1, 8), 5));
        System.out.println("arrays double " + splits(Arrays.spliterator(new double[2]), 3));
        System.out.println("arrays object " + splits(Arrays.spliterator(new String[3]), 3));

        Spliterator<Integer> whole = Spliterators.spliteratorUnknownSize(upTo(5000), 0);
        Spliterator<Integer> part = whole.trySplit();
        Spliterator<Integer> half = part.trySplit();
        System.out.println("unknown part " + est(part) + " " + est(half) + " " + rest(half) + " " + rest(part) + " "
                + rest(whole));
        Spliterator<Integer> four = Spliterators.spliterator(upTo(5000), 5000, 0);
        four.tryAdvance(x -> { });
        Spliterator<Integer> first = four.trySplit();
        System.out.println("after advance " + est(four) + " " + rest(first) + " " + rest(four));
        System.out.println("iterable " + splits(((Iterable<Integer>) () -> upTo(3)).spliterator(), 2));
    }

    static void partial() {
        List<Map.Entry<String, Collection<Integer>>> all = List.of(
                Map.entry("ArrayList", fill(new ArrayList<>(), 10)),
                Map.entry("ArrayDeque", fill(new ArrayDeque<>(), 10)),
                Map.entry("PriorityQueue", fill(new PriorityQueue<>(), 10)),
                Map.entry("LinkedList", fill(new LinkedList<>(), 10)),
                Map.entry("LinkedHashSet", fill(new LinkedHashSet<>(), 10)),
                Map.entry("HashSet", fill(new HashSet<>(), 10)));
        for (var named : all) {
            Spliterator<Integer> s = named.getValue().spliterator();
            s.tryAdvance(x -> { });
            String before = est(s);
            Spliterator<Integer> t = s.trySplit();
            System.out.println(named.getKey() + " part way " + before + " " + (t == null ? "null" : rest(t)) + " " + rest(s));
            String nulls = named.getKey();
            try {
                named.getValue().spliterator().tryAdvance(null);
                nulls += " accepts";
            } catch (NullPointerException e) {
                nulls += " throws";
            }
            try {
                named.getValue().spliterator().forEachRemaining(null);
                nulls += " accepts";
            } catch (NullPointerException e) {
                nulls += " throws";
            }
            System.out.println(nulls);
        }
    }

    static void tables() {
        HashMap<Integer, Integer> grown = new HashMap<>();
        for (int i = 0; i < 40; i++) {
            grown.put(i * 7, i);
        }
        for (int i = 3; i < 40; i++) {
            grown.remove(i * 7);
        }
        Spliterator<Integer> keys = grown.keySet().spliterator();
        Spliterator<Integer> low = keys.trySplit();
        System.out.println("sparse table " + rest(low) + " " + rest(keys));
        Set<Integer> presized = new HashSet<>(1000);
        presized.add(1);
        presized.add(700);
        System.out.println("presized " + splits(presized.spliterator(), 3));
        Spliterator<Integer> high = presized.spliterator();
        Spliterator<Integer> half = high.trySplit();
        System.out.println("presized halves " + rest(half) + " " + rest(high));
        Set<String> collisions = new HashSet<>(List.of("Aa", "BB", "AaAa", "BBBB", "AaBB"));
        System.out.println("chain " + splits(collisions.spliterator(), 2));
        Spliterator<String> chain = collisions.spliterator();
        chain.tryAdvance(x -> { });
        Spliterator<String> split = chain.trySplit();
        System.out.println("chain part way " + (split == null ? "null" : rest(split)) + " " + rest(chain));
    }

    static void wrappers() {
        Map<Integer, String> base = new TreeMap<>(Map.of(1, "a", 2, "b", 3, "c"));
        for (var entries : List.of(Collections.unmodifiableMap(base).entrySet(),
                Collections.unmodifiableMap(new LinkedHashMap<>(base)).entrySet())) {
            Spliterator<Map.Entry<Integer, String>> s = entries.spliterator();
            Spliterator<Map.Entry<Integer, String>> t = s.trySplit();
            Consumer<Map.Entry<Integer, String>> set = e -> {
                try {
                    e.setValue("changed");
                    System.out.println("set " + e);
                } catch (UnsupportedOperationException x) {
                    System.out.println("read only " + e);
                }
            };
            if (t != null) {
                t.forEachRemaining(set);
            }
            s.forEachRemaining(set);
            entries.stream().findFirst().ifPresent(set);
        }
        OwnGet own = new OwnGet();
        own.add(1);
        own.add(2);
        System.out.println("own get " + rest(own.spliterator()) + " " + own.stream().toList());
    }

    /** A stream reads the size when the terminal operation starts, so later changes count. */
    static void streams() {
        List<Collection<Integer>> all = List.of(new ArrayList<>(), new LinkedList<>(), new HashSet<>(),
                new LinkedHashSet<>(), new TreeSet<>(), new ArrayDeque<>(), new PriorityQueue<>(), new Vector<>(),
                new TreeSet<>(Comparator.<Integer>reverseOrder()).descendingSet());
        for (Collection<Integer> c : all) {
            c.add(1);
            Stream<Integer> counted = c.stream();
            Stream<Integer> collected = c.stream();
            Stream<Integer> listed = Collections.unmodifiableCollection(c).stream();
            c.add(2);
            c.add(3);
            System.out.println(counted.count() + " " + collected.toArray().length + " " + listed.toList().size() + " "
                    + c.stream().skip(1).count() + " " + c.stream().sorted().toList() + " "
                    + c.stream().distinct().count());
        }
    }

    public static void main(String[] args) {
        changes("ArrayList", true, () -> fill(new ArrayList<>(), 4));
        changes("subList", true, () -> fill(new ArrayList<>(), 6).subList(1, 5));
        changes("Vector", true, () -> fill(new Vector<>(), 4));
        changes("PriorityQueue", true, () -> fill(new PriorityQueue<>(), 4));
        changes("RandomAccess list", true, GrowingList::new);
        changes("HashSet", true, () -> fill(new HashSet<>(), 4));
        changes("HashMap keys", false, () -> {
            HashMap<Integer, Integer> map = new HashMap<>(Map.of(0, 0, 1, 1, 2, 2, 3, 3));
            return new java.util.AbstractCollection<>() {
                public Iterator<Integer> iterator() {
                    return map.keySet().iterator();
                }

                public int size() {
                    return map.size();
                }

                @Override
                public boolean add(Integer x) {
                    return map.put(x, x) == null;
                }

                @Override
                public Spliterator<Integer> spliterator() {
                    return map.keySet().spliterator();
                }
            };
        });
        changes("LinkedList", false, () -> fill(new LinkedList<>(), 4));
        changes("LinkedHashSet", false, () -> fill(new LinkedHashSet<>(), 4));
        changes("TreeSet", false, () -> fill(new TreeSet<>(), 4));
        late("ArrayDeque", fill(new ArrayDeque<>(), 4), c -> c.add(9));
        TreeSet<Integer> tree = fill(new TreeSet<>(), 4);
        late("tree view", tree.headSet(100), c -> c.add(9));
        late("unmodifiable list", Collections.unmodifiableList(fill(new ArrayList<>(), 4)), c -> { });
        partial();
        tables();
        wrappers();
        streams();
        factories();
        Spliterator.OfInt ints = Arrays.spliterator(new int[] {1, 2, 3, 4});
        Spliterator.OfLong longs = Arrays.spliterator(new long[] {1, 2, 3, 4});
        Spliterator.OfDouble doubles = Arrays.spliterator(new double[] {1, 2, 3, 4});
        Spliterator.OfInt firstInts = ints.trySplit();
        Spliterator.OfLong firstLongs = longs.trySplit();
        Spliterator.OfDouble firstDoubles = doubles.trySplit();
        System.out.println("primitive splits " + firstInts.estimateSize() + " " + ints.estimateSize()
                + " " + firstLongs.estimateSize() + " " + longs.estimateSize()
                + " " + firstDoubles.estimateSize() + " " + doubles.estimateSize());
    }
}
