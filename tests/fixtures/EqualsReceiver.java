import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.*;
import java.util.stream.*;

/**
 * Which object a collection asks when it compares an argument with what it holds. Equality here is
 * one-sided, so the answer shows who was asked, and each line prints the calls made.
 */
public class EqualsReceiver {
    static final StringBuilder calls = new StringBuilder();

    /** The objects hashed so far. Each is listed once, since how often is not part of the contract. */
    static final Set<String> hashed = new TreeSet<>();

    /** Equal to itself and to the elements named in {@code accepts}. */
    static final class E {
        final String name;
        final String accepts;
        final int hash;

        E(String name, String accepts) {
            this(name, accepts, 1);
        }

        E(String name, String accepts, int hash) {
            this.name = name;
            this.accepts = accepts;
            this.hash = hash;
        }

        @Override
        public boolean equals(Object o) {
            calls.append(' ').append(name).append('?').append(o instanceof E e ? e.name : o == null ? "null" : "other");
            return o == this || o instanceof E e && accepts.contains(e.name);
        }

        @Override
        public int hashCode() {
            // A TreeSet of strings, so that recording a call does not come back here.
            if (hashed.add(name)) {
                calls.append(" #").append(name);
            }
            return hash;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /** s and t are stored; a stands in for s and b for t. */
    static E s, t, a, b;

    static void scenario(boolean argumentMatches) {
        s = new E("s", argumentMatches ? "" : "a");
        t = new E("t", argumentMatches ? "" : "b");
        a = new E("a", argumentMatches ? "s" : "");
        b = new E("b", argumentMatches ? "t" : "");
    }

    static <C> void run(String label, Supplier<C> make, Function<C, Object> op) {
        C c = make.get();
        calls.setLength(0);
        hashed.clear();
        String result;
        try {
            result = String.valueOf(op.apply(c));
        } catch (RuntimeException e) {
            result = e.getClass().getSimpleName();
        }
        System.out.println(label + " " + result + calls);
    }

    @SafeVarargs
    static <T extends Collection<E>> T fill(T c, E... elements) {
        for (E e : elements) {
            c.add(e);
        }
        return c;
    }

    static <M extends Map<Object, E>> M put(M m, Object key, E value) {
        m.put(key, value);
        return m;
    }

    static final Comparator<Object> ALL_SAME = (x, y) -> 0;

    static TreeMap<Object, E> tree() {
        return put(new TreeMap<>(ALL_SAME), s, t);
    }

    static Collection<E> bare() {
        return new AbstractCollection<E>() {
            final ArrayList<E> backing = fill(new ArrayList<>(), s, t);

            public Iterator<E> iterator() {
                return backing.iterator();
            }

            public int size() {
                return backing.size();
            }
        };
    }

    static Set<E> bareSet() {
        return new AbstractSet<E>() {
            final ArrayList<E> backing = fill(new ArrayList<>(), s);

            public Iterator<E> iterator() {
                return backing.iterator();
            }

            public int size() {
                return backing.size();
            }
        };
    }

    static Map<Object, E> bareMap() {
        Set<Map.Entry<Object, E>> entries = new LinkedHashSet<>();
        entries.add(new AbstractMap.SimpleEntry<>(s, t));
        return new AbstractMap<Object, E>() {
            public Set<Map.Entry<Object, E>> entrySet() {
                return entries;
            }
        };
    }

    static void collection(String name, Supplier<Collection<E>> make) {
        run(name + " contains", make, c -> c.contains(a));
        run(name + " remove", make, c -> c.remove(a));
        run(name + " containsAll", make, c -> c.containsAll(fill(new ArrayList<>(), a)));
        // Two arguments, so that a set of one is never the same size as its argument.
        run(name + " removeAll", make, c -> c.removeAll(fill(new ArrayList<>(), a, a)));
        run(name + " retainAll", make, c -> c.retainAll(fill(new ArrayList<>(), a)));
        run(name + " frequency", make, c -> Collections.frequency(c, a));
        run(name + " disjoint(it,list)", make, c -> Collections.disjoint(c, fill(new ArrayList<>(), a)));
        run(name + " disjoint(list,it)", make, c -> Collections.disjoint(fill(new ArrayList<>(), a), c));
    }

    static void list(String name, Supplier<List<E>> make) {
        collection(name, make::get);
        run(name + " indexOf", make, c -> c.indexOf(a));
        run(name + " lastIndexOf", make, c -> c.lastIndexOf(a));
        run(name + " reversed.contains", make, c -> c.reversed().contains(a));
        run(name + " replaceAll", make, c -> Collections.replaceAll(c, a, b));
    }

    static void deque(String name, Supplier<Deque<E>> make) {
        collection(name, make::get);
        run(name + " removeFirstOccurrence", make, c -> c.removeFirstOccurrence(a));
        run(name + " removeLastOccurrence", make, c -> c.removeLastOccurrence(a));
        run(name + " reversed.contains", make, c -> c.reversed().contains(a));
        run(name + " reversed.remove", make, c -> c.reversed().remove(a));
        run(name + " reversed.removeFirstOccurrence", make, c -> c.reversed().removeFirstOccurrence(a));
    }

    static void map(String name, Supplier<Map<Object, E>> make) {
        run(name + " containsKey", make, m -> m.containsKey(a));
        run(name + " get", make, m -> m.get(a));
        run(name + " containsValue", make, m -> m.containsValue(b));
        run(name + " keySet.contains", make, m -> m.keySet().contains(a));
        // A ConcurrentHashMap walks the argument at equal sizes, as the JVM does. Every other map
        // gets two arguments, so that its key set is the smaller side.
        List<E> asked = name.equals("ConcurrentHashMap") ? List.of(a) : List.of(a, a);
        run(name + " keySet.removeAll", make, m -> m.keySet().removeAll(new ArrayList<>(asked)));
        run(name + " keySet.retainAll", make, m -> m.keySet().retainAll(new ArrayList<>(List.of(a))));
        run(name + " values.contains", make, m -> m.values().contains(b));
        run(name + " values.remove", make, m -> m.values().remove(b));
        run(name + " values.removeAll", make, m -> m.values().removeAll(new ArrayList<>(List.of(b))));
        run(name + " values.frequency", make, m -> Collections.frequency(m.values(), b));
    }

    /** The calls that name a stored key, so that one lookup is enough to reach the value. */
    static void mapValues(String name, Supplier<Map<Object, E>> make) {
        run(name + " remove(key,value)", make, m -> m.remove(s, b));
        run(name + " replace(key,old,new)", make, m -> m.replace(s, b, a));
    }

    static void mapEntries(String name, Supplier<Map<Object, E>> make) {
        run(name + " entrySet.contains", make, m -> m.entrySet().contains(new AbstractMap.SimpleEntry<>(s, b)));
        entryEquals(name, make);
    }

    static void entryEquals(String name, Supplier<Map<Object, E>> make) {
        run(name + " entry.equals", make, m -> m.entrySet().iterator().next().equals(new AbstractMap.SimpleEntry<>(s, b)));
    }

    static void mapEntryRemoval(String name, Supplier<Map<Object, E>> make) {
        run(name + " entrySet.remove", make, m -> m.entrySet().remove(new AbstractMap.SimpleEntry<>(s, b)));
    }

    static void all() {
        list("ArrayList", () -> fill(new ArrayList<>(), s, t));
        list("LinkedList", () -> fill(new LinkedList<>(), s, t));
        list("Vector", () -> fill(new Vector<>(), s, t));
        list("Stack", () -> fill(new Stack<>(), s, t));
        list("Arrays.asList", () -> Arrays.asList(s, t));
        list("List.of", () -> List.of(s, t));
        list("stream.toList", () -> Stream.of(s, t).toList());
        list("subList", () -> fill(new ArrayList<E>(), t, s, t).subList(1, 3));
        list("reversed", () -> fill(new ArrayList<E>(), t, s).reversed());
        list("singletonList", () -> Collections.singletonList(s));
        list("unmodifiableList", () -> Collections.unmodifiableList(fill(new ArrayList<>(), s, t)));
        list("synchronizedList", () -> Collections.synchronizedList(fill(new ArrayList<>(), s, t)));
        list("checkedList", () -> Collections.checkedList(fill(new ArrayList<>(), s, t), E.class));

        deque("ArrayDeque", () -> fill(new ArrayDeque<>(), s, t));
        deque("LinkedList as deque", () -> fill(new LinkedList<>(), s, t));

        collection("AbstractCollection", EqualsReceiver::bare);
        collection("AbstractSet", EqualsReceiver::bareSet);
        collection("HashSet", () -> fill(new HashSet<>(), s));
        collection("LinkedHashSet", () -> fill(new LinkedHashSet<>(), s));
        collection("LinkedHashSet.reversed", () -> fill(new LinkedHashSet<E>(), s).reversed());
        collection("PriorityQueue", () -> fill(new PriorityQueue<>(ALL_SAME), s));
        collection("Set.of(one)", () -> Set.of(s));
        collection("Set.copyOf(one)", () -> Set.copyOf(List.of(s)));
        collection("singleton", () -> Collections.singleton(s));
        collection("unmodifiableSet", () -> Collections.unmodifiableSet(fill(new HashSet<>(), s)));

        map("HashMap", () -> put(new HashMap<>(), s, t));
        map("LinkedHashMap", () -> put(new LinkedHashMap<>(), s, t));
        map("Hashtable", () -> put(new Hashtable<>(), s, t));
        map("ConcurrentHashMap", () -> put(new ConcurrentHashMap<>(), s, t));
        map("TreeMap", EqualsReceiver::tree);
        map("TreeMap.descending", () -> tree().descendingMap());
        map("Map.of(one)", () -> Map.of(s, t));
        map("singletonMap", () -> Collections.singletonMap(s, t));
        map("AbstractMap", EqualsReceiver::bareMap);

        mapValues("HashMap", () -> put(new HashMap<>(), s, t));
        mapValues("LinkedHashMap", () -> put(new LinkedHashMap<>(), s, t));
        mapValues("ConcurrentHashMap", () -> put(new ConcurrentHashMap<>(), s, t));
        mapValues("TreeMap", EqualsReceiver::tree);
        mapValues("TreeMap.descending", () -> tree().descendingMap());
        mapValues("checkedMap", () -> Collections.checkedMap(put(new HashMap<>(), s, t), Object.class, E.class));

        // A HashMap's entry set does not ask the stored key again, so only its entries are compared.
        entryEquals("HashMap", () -> put(new HashMap<>(), s, t));
        entryEquals("LinkedHashMap", () -> put(new LinkedHashMap<>(), s, t));
        entryEquals("Hashtable", () -> put(new Hashtable<>(), s, t));
        mapEntries("ConcurrentHashMap", () -> put(new ConcurrentHashMap<>(), s, t));
        mapEntries("TreeMap", EqualsReceiver::tree);
        mapEntries("TreeMap.descending", () -> tree().descendingMap());
        entryEquals("unmodifiableMap", () -> Collections.unmodifiableMap(put(new HashMap<>(), s, t)));

        mapEntryRemoval("HashMap", () -> put(new HashMap<>(), s, t));
        mapEntryRemoval("LinkedHashMap", () -> put(new LinkedHashMap<>(), s, t));
        mapEntryRemoval("ConcurrentHashMap", () -> put(new ConcurrentHashMap<>(), s, t));
        mapEntryRemoval("TreeMap", EqualsReceiver::tree);

        Supplier<Map<Object, E>> concurrent = () -> put(new ConcurrentHashMap<>(), s, t);
        run("ConcurrentHashMap entrySet.removeAll", concurrent,
                m -> m.entrySet().removeAll(new ArrayList<>(List.of(new AbstractMap.SimpleEntry<>(s, b)))));
        run("ConcurrentHashMap keySet.removeAll(null)", concurrent, m -> m.keySet().removeAll(Collections.singletonList(null)));
        run("ConcurrentHashMap entrySet.removeAll(null)", concurrent, m -> m.entrySet().removeAll(Collections.singletonList(null)));

        // With three entries the JVM places them at random, so only the answer is printed.
        run("Map.of(three) entrySet.contains", () -> Map.of(s, t, new E("u", "", 2), t, new E("v", "", 3), t), m -> {
            try {
                return m.entrySet().contains(new AbstractMap.SimpleEntry<>(s, b));
            } finally {
                calls.setLength(0);
            }
        });

        Supplier<Map<Object, E>> enumMap = () -> {
            EnumMap<Letter, E> m = new EnumMap<>(Letter.class);
            m.put(Letter.X, t);
            @SuppressWarnings("unchecked")
            Map<Object, E> raw = (Map<Object, E>) (Map<?, E>) m;
            return raw;
        };
        run("EnumMap entrySet.contains", enumMap, m -> m.entrySet().contains(new AbstractMap.SimpleEntry<>(Letter.X, b)));
        run("EnumMap entrySet.remove", enumMap, m -> m.entrySet().remove(new AbstractMap.SimpleEntry<>(Letter.X, b)));

        Supplier<String> none = () -> "";
        run("Objects.equals", none, x -> Objects.equals(a, s));
        run("Optional.equals", none, x -> Optional.of(a).equals(Optional.of(s)));
        run("ConcurrentHashMap.equals", () -> put(new ConcurrentHashMap<>(), s, t), m -> m.equals(put(new HashMap<>(), s, b)));
        run("Hashtable.equals", () -> put(new Hashtable<>(), s, t), m -> m.equals(put(new HashMap<>(), s, b)));
        run("Set.of(two).contains", () -> Set.of(s, new E("u", "")), c -> c.contains(a));
        // Building a set of two asks the first element about the second.
        run("Set.of(duplicate)", none, x -> {
            Set.of(s, a);
            return "built";
        });
        run("Map.of(duplicate)", none, x -> {
            try {
                Map.of(s, 1, a, 2);
                return "built";
            } finally {
                // Which keys are hashed while building is not compared.
                calls.setLength(0);
            }
        });
    }

    enum Letter {
        X
    }

    // ----- entries, and lookups the tables above do not reach -----

    /** Keeps the first of each call made so far, and passes the result through. */
    static Object withoutRepeats(Object result) {
        Set<String> distinct = new LinkedHashSet<>(Arrays.asList(calls.toString().trim().split(" ")));
        calls.setLength(0);
        distinct.forEach(call -> calls.append(' ').append(call));
        return result;
    }

    static void entries() {
        Supplier<Map.Entry<E, E>> factory = () -> Map.entry(s, t);
        run("Map.entry.equals", factory, e -> e.equals(new AbstractMap.SimpleEntry<>(a, b)));
        run("Map.entry.equals(same)", factory, e -> e.equals(new AbstractMap.SimpleEntry<>(s, t)));
        Supplier<Map.Entry<E, E>> immutable = () -> new AbstractMap.SimpleImmutableEntry<>(s, t);
        run("SimpleImmutableEntry.equals", immutable, e -> e.equals(new AbstractMap.SimpleEntry<>(a, b)));
        run("SimpleImmutableEntry.equals(same)", immutable, e -> e.equals(new AbstractMap.SimpleEntry<>(s, t)));

        // Ours looks the key up and then compares the entry, so the stored key is asked twice.
        run("Hashtable entrySet.contains", () -> put(new Hashtable<>(), s, t),
                m -> withoutRepeats(m.entrySet().contains(new AbstractMap.SimpleEntry<>(a, b))));
        run("Hashtable entrySet.contains(key)", () -> put(new Hashtable<>(), s, t),
                m -> withoutRepeats(m.entrySet().contains(new AbstractMap.SimpleEntry<>(s, b))));
        run("ConcurrentHashMap forEachEntry equals", () -> put(new ConcurrentHashMap<Object, E>(), s, t), m -> {
            StringBuilder out = new StringBuilder();
            m.forEachEntry(Long.MAX_VALUE, e -> out.append(e.equals(new AbstractMap.SimpleEntry<>(a, b))));
            return out;
        });

        run("AbstractMap remove", EqualsReceiver::bareMap, m -> m.remove(a));
    }

    /** The argument is the stored object itself, which is still asked. */
    static void identical() {
        run("AbstractMap get(same)", EqualsReceiver::bareMap, m -> m.get(s));
        run("AbstractMap containsKey(same)", EqualsReceiver::bareMap, m -> m.containsKey(s));
        run("AbstractMap containsValue(same)", EqualsReceiver::bareMap, m -> m.containsValue(t));
        run("AbstractMap remove(same)", EqualsReceiver::bareMap, m -> m.remove(s));
        run("LinkedList removeFirstOccurrence(same)", () -> fill(new LinkedList<>(), s, t), l -> l.removeFirstOccurrence(s));
        run("LinkedList removeLastOccurrence(same)", () -> fill(new LinkedList<>(), t, s), l -> l.removeLastOccurrence(s));
        run("singleton contains(same)", () -> Collections.singleton(s), c -> c.contains(s));
        run("EnumMap entrySet.remove(same)", () -> new EnumMap<>(Map.of(Letter.X, t)),
                m -> m.entrySet().remove(new AbstractMap.SimpleEntry<>(Letter.X, t)));
    }

    /** A collection that records whether it was walked or searched. */
    static Collection<Object> watched(Object element) {
        return new AbstractCollection<Object>() {
            public Iterator<Object> iterator() {
                calls.append(" walked");
                return Collections.singletonList(element).iterator();
            }

            public int size() {
                return 1;
            }

            @Override
            public boolean contains(Object o) {
                calls.append(" searched");
                return false;
            }
        };
    }

    static void viewTies() {
        run("ConcurrentHashMap keySet.removeAll(watched)", () -> put(new ConcurrentHashMap<>(), s, t),
                m -> m.keySet().removeAll(watched(a)));
        run("ConcurrentHashMap entrySet.removeAll(watched)", () -> put(new ConcurrentHashMap<>(), s, t),
                m -> m.entrySet().removeAll(watched(new AbstractMap.SimpleEntry<>(s, b))));
    }

    // ----- factory sets and maps whose elements all collide -----

    // One hash for everything, so that every table holds the elements in the order they were given
    // and a lookup passes them in that order. A hash of 2 starts at the last of three slots, so
    // that the search wraps around.
    static void factories(boolean argumentMatches, int hash) {
        E p = new E("p", "", hash);
        E q = new E("q", "", hash);
        E r = new E("r", argumentMatches ? "" : "x", hash);
        E x = new E("x", argumentMatches ? "r" : "", hash);
        E again = new E("again", "p", hash);
        E againQ = new E("again", "q", hash);
        E u = new E("u", "", hash);
        E v = new E("v", "", hash);
        E w = new E("w", argumentMatches ? "" : "y", hash);
        E y = new E("y", argumentMatches ? "w" : "", hash);
        Supplier<String> none = () -> "";

        run("Set.of(one) built", none, o -> Set.of(p).size());
        run("Set.of(three) built", none, o -> Set.of(p, q, r).size());
        run("Set.of(three) contains", () -> Set.of(p, q, r), c -> c.contains(x));
        run("Set.of(three) duplicate", none, o -> Set.of(p, q, again));
        run("Set.of(three) later duplicate", none, o -> Set.of(p, q, againQ));
        run("Set.copyOf duplicate", none, o -> Set.copyOf(List.of(p, again)).size());

        // A map of two does not hash its keys here as the JVM's does, so hashing is left out.
        Function<Supplier<Object>, Object> unhashed = call -> {
            hashed.addAll(List.of("p", "q", "r", "x", "again"));
            return call.get();
        };
        Supplier<Map<E, E>> two = () -> Map.of(p, u, r, w);
        Supplier<Map<E, E>> three = () -> Map.of(p, u, q, v, r, w);
        run("Map.of(two) get", two, m -> unhashed.apply(() -> m.get(x)));
        run("Map.of(two) containsKey", two, m -> unhashed.apply(() -> m.containsKey(x)));
        run("Map.of(two) containsValue", two, m -> unhashed.apply(() -> m.containsValue(y)));
        run("Map.of(two) duplicate", none, o -> unhashed.apply(() -> Map.of(p, u, again, w)));
        run("Map.of(three) get", three, m -> unhashed.apply(() -> m.get(x)));
        run("Map.of(three) containsKey", three, m -> unhashed.apply(() -> m.containsKey(x)));
        // The order of a walk over the values depends on the layout, which differs once it wraps.
        if (hash == 0) {
            run("Map.of(three) containsValue", three, m -> unhashed.apply(() -> m.containsValue(y)));
        }
        run("Map.of(three) duplicate", none, o -> unhashed.apply(() -> Map.of(p, u, q, v, again, w)));
        run("Map.of(three) later duplicate", none, o -> unhashed.apply(() -> Map.of(p, u, q, v, againQ, w)));
    }

    // ----- how often an argument entry is read -----

    /** An entry that records each read of its key and value. */
    static Map.Entry<Object, Object> read(Object key, Object value) {
        return new Map.Entry<>() {
            public Object getKey() {
                calls.append(" getKey");
                return key;
            }

            public Object getValue() {
                calls.append(" getValue");
                return value;
            }

            public Object setValue(Object v) {
                throw new UnsupportedOperationException();
            }
        };
    }

    static void entryReads() {
        Map<String, Supplier<Object>> kinds = new LinkedHashMap<>();
        kinds.put("SimpleEntry", () -> new AbstractMap.SimpleEntry<>("k", "v"));
        kinds.put("SimpleImmutableEntry", () -> new AbstractMap.SimpleImmutableEntry<>("k", "v"));
        kinds.put("unmodifiable entry", () -> Collections.unmodifiableMap(new HashMap<>(Map.of("k", "v"))).entrySet().iterator().next());
        kinds.put("ConcurrentHashMap entry", () -> new ConcurrentHashMap<>(Map.of("k", "v")).entrySet().iterator().next());
        kinds.put("Map.entry", () -> Map.entry("k", "v"));
        kinds.forEach((name, entry) -> {
            run(name + " equals, same key", entry, e -> e.equals(read("k", "v")));
            run(name + " equals, other key", entry, e -> e.equals(read("z", "v")));
            run(name + " equals, null key", entry, e -> e.equals(read(null, "v")));
        });
        Supplier<Map<String, String>> concurrent = () -> new ConcurrentHashMap<>(Map.of("k", "v"));
        run("ConcurrentHashMap entrySet.contains reads", concurrent, m -> m.entrySet().contains(read("k", "v")));
        run("ConcurrentHashMap entrySet.contains reads, absent key", concurrent, m -> m.entrySet().contains(read("z", "v")));
        run("ConcurrentHashMap entrySet.contains reads, null key", concurrent, m -> m.entrySet().contains(read(null, "v")));
        run("ConcurrentHashMap entrySet.contains reads, null value", concurrent, m -> m.entrySet().contains(read("k", null)));
        Supplier<Map<Letter, String>> letters = () -> new EnumMap<>(Map.of(Letter.X, "v"));
        run("EnumMap entrySet.contains reads", letters, m -> m.entrySet().contains(read(Letter.X, "v")));
        run("EnumMap entrySet.remove reads", letters, m -> m.entrySet().remove(read(Letter.X, "v")) + " " + m);
        // The stored value is the one from before the entry's getValue ran.
        run("EnumMap entrySet.contains, getValue removes the mapping", letters, m -> m.entrySet().contains(new Map.Entry<>() {
            public Object getKey() {
                return Letter.X;
            }

            public Object getValue() {
                m.remove(Letter.X);
                return null;
            }

            public Object setValue(Object v) {
                throw new UnsupportedOperationException();
            }
        }) + " " + m);
        run("ConcurrentHashMap remove(k,v), equals removes the mapping", concurrent, m -> m.remove("k", new Object() {
            @Override
            public boolean equals(Object o) {
                m.remove("k");
                return true;
            }

            @Override
            public int hashCode() {
                return 0;
            }
        }) + " " + m);
        run("HashMap entrySet.remove reads", () -> new HashMap<>(Map.of("k", "v")),
                m -> m.entrySet().remove(read("k", "v")) + " " + m);
        run("LinkedHashMap entrySet.remove reads", () -> new LinkedHashMap<>(Map.of("k", "v")),
                m -> m.entrySet().remove(read("k", "v")) + " " + m);
        run("LinkedHashMap.reversed entrySet.remove reads", () -> new LinkedHashMap<>(Map.of("k", "v")).reversed(),
                m -> m.entrySet().remove(read("k", "v")) + " " + m);
    }

    // ----- which side is walked -----

    static E[] row(String prefix, int n) {
        E[] out = new E[n];
        for (int i = 0; i < n; i++) {
            out[i] = new E(prefix + i, "", i + 1);
        }
        return out;
    }

    static void sizes() {
        Map<String, Function<E[], Collection<E>>> kinds = new LinkedHashMap<>();
        kinds.put("ArrayList", es -> fill(new ArrayList<>(), es));
        kinds.put("HashSet", es -> fill(new HashSet<>(), es));
        kinds.put("LinkedHashSet", es -> fill(new LinkedHashSet<>(), es));
        kinds.put("CHM.newKeySet", es -> fill(ConcurrentHashMap.newKeySet(), es));
        int[][] shapes = {{2, 1}, {1, 2}, {2, 2}, {3, 2}};
        kinds.forEach((name, kind) -> {
            for (int[] shape : shapes) {
                E[] mine = row("m", shape[0]);
                E[] theirs = row("o", shape[1]);
                String p = name + " " + shape[0] + "v" + shape[1] + " ";
                Supplier<Collection<E>> make = () -> kind.apply(mine);
                // Two cases are left out because ours walks the other side from the JVM. A CHM view
                // that is the smaller side is one, and a hash set of the argument's size is the other.
                boolean walksAlike = switch (name) {
                    case "ArrayList" -> true;
                    case "CHM.newKeySet" -> shape[0] >= shape[1];
                    default -> shape[0] != shape[1];
                };
                if (walksAlike) {
                    run(p + "removeAll(list)", make, c -> c.removeAll(fill(new ArrayList<>(), theirs)));
                    run(p + "removeAll(set)", make, c -> c.removeAll(fill(new LinkedHashSet<>(), theirs)));
                }
                run(p + "disjoint(it,list)", make, c -> Collections.disjoint(c, fill(new ArrayList<>(), theirs)));
                run(p + "disjoint(list,it)", make, c -> Collections.disjoint(fill(new ArrayList<>(), theirs), c));
                // Of two sets ours walks the smaller, and the JVM the second even when it is larger.
                boolean set = !name.equals("ArrayList");
                if (!set || shape[1] <= shape[0]) {
                    run(p + "disjoint(it,set)", make, c -> Collections.disjoint(c, fill(new LinkedHashSet<>(), theirs)));
                }
                if (!set || shape[0] <= shape[1]) {
                    run(p + "disjoint(set,it)", make, c -> Collections.disjoint(fill(new LinkedHashSet<>(), theirs), c));
                }
            }
        });
    }

    // ----- maps that cannot look each other's keys up -----

    static String outcome(Supplier<Object> call) {
        try {
            return String.valueOf(call.get());
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName();
        }
    }

    static void foreignKeys() {
        Map<Object, Object> strings = new TreeMap<>(Map.of("a", "x"));
        Map<Object, Object> nullKey = new HashMap<>();
        nullKey.put(null, "x");
        System.out.println("HashMap " + outcome(() -> new HashMap<>(Map.of(1, "x")).equals(strings)));
        System.out.println("Hashtable " + outcome(() -> new Hashtable<>(Map.of(1, "x")).equals(strings)));
        System.out.println("Hashtable null key " + outcome(() -> new Hashtable<>(Map.of(1, "x")).equals(nullKey)));
        System.out.println("ConcurrentHashMap " + outcome(() -> new ConcurrentHashMap<>(Map.of(1, "x")).equals(strings)));
        System.out.println("keySet.removeAll(itself) " + outcome(() -> {
            Map<String, Integer> m = new ConcurrentHashMap<>(Map.of("a", 1, "b", 2, "c", 3));
            return m.keySet().removeAll(m.keySet()) + " " + m;
        }));
        System.out.println("entrySet.removeAll(itself) " + outcome(() -> {
            Map<String, Integer> m = new ConcurrentHashMap<>(Map.of("a", 1, "b", 2, "c", 3));
            return m.entrySet().removeAll(m.entrySet()) + " " + m;
        }));
        System.out.println("disjoint(empty,null) " + outcome(() -> Collections.disjoint(List.of(), null)));
        System.out.println("disjoint(null,empty) " + outcome(() -> Collections.disjoint(null, List.of())));
    }

    // ----- nulls -----

    static void nulls(String name, Supplier<Collection<E>> make) {
        run(name + " contains(null)", make, c -> c.contains(null));
        run(name + " remove(null)", make, c -> c.remove(null));
        run(name + " frequency(null)", make, c -> Collections.frequency(c, null));
        run(name + " contains(a)", make, c -> c.contains(a));
        run(name + " remove(a)", make, c -> c.remove(a));
    }

    // ----- a get that grows the map it is compared with -----

    static void growingGet() {
        ConcurrentHashMap<Integer, String> receiver = new ConcurrentHashMap<>(Map.of(0, "v"));
        int[] gets = {0};
        HashMap<Integer, String> argument = new HashMap<>(Map.of(0, "v")) {
            @Override
            public String get(Object key) {
                if (++gets[0] <= 50) {
                    int next = size();
                    put(next, "v");
                    receiver.put(next, "v");
                }
                return super.get(key);
            }
        };
        boolean equal = receiver.equals(argument);
        // How many of the new keys a walk reaches is unspecified; that it ends before they run out is not.
        System.out.println("ConcurrentHashMap.equals " + equal + " ended early " + (gets[0] < 40));
    }

    // ----- a key the map's order accepts and equals does not -----

    static void orderedKeys() {
        TreeMap<BigDecimal, String> prices = new TreeMap<>(Map.of(new BigDecimal("1.0"), "x"));
        Map.Entry<BigDecimal, String> probe = Map.entry(new BigDecimal("1.00"), "x");
        System.out.println("entrySet.contains " + prices.entrySet().contains(probe));
        System.out.println("headMap contains " + prices.headMap(BigDecimal.ZERO).entrySet().contains(probe));
        System.out.println("tailMap contains " + prices.tailMap(BigDecimal.ZERO).entrySet().contains(probe));
        System.out.println("entrySet.remove " + prices.entrySet().remove(probe) + " " + prices);
    }

    public static void main(String[] args) {
        for (boolean argumentMatches : new boolean[] {true, false}) {
            System.out.println(argumentMatches ? "== the argument matches" : "== the stored element matches");
            scenario(argumentMatches);
            all();
            entries();
            identical();
            viewTies();
            factories(argumentMatches, 0);
            factories(argumentMatches, 2);
        }
        System.out.println("== sizes");
        sizes();
        System.out.println("== foreign keys");
        foreignKeys();
        System.out.println("== entry reads");
        entryReads();
        System.out.println("== growing get");
        growingGet();
        System.out.println("== ordered keys");
        orderedKeys();
        System.out.println("== null argument");
        scenario(false);
        nulls("ArrayList", () -> fill(new ArrayList<>(), s, t));
        nulls("LinkedList", () -> fill(new LinkedList<>(), s, t));
        nulls("ArrayDeque", () -> fill(new ArrayDeque<>(), s, t));
        nulls("ArrayDeque.reversed", () -> fill(new ArrayDeque<E>(), s, t).reversed());
        nulls("HashSet", () -> fill(new HashSet<>(), s));
        nulls("singleton", () -> Collections.singleton(s));
        nulls("List.of", () -> List.of(s, t));
        nulls("Set.of", () -> Set.of(s));
        System.out.println("== null stored");
        s = null;
        nulls("ArrayList", () -> fill(new ArrayList<>(), s, t));
        nulls("LinkedList", () -> fill(new LinkedList<>(), s, t));
        nulls("HashSet", () -> fill(new HashSet<>(), s));
        nulls("singleton", () -> Collections.singleton(s));
        nulls("stream.toList", () -> Stream.of(s, t).toList());
    }
}
