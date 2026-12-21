import java.io.*;
import java.util.*;
import java.util.function.*;

/**
 * Contracts that hold across the collection and map classes: summary statistics combine, null function
 * arguments, entry set lookups of foreign objects, and clones that share no view with their original.
 */
public class UtilContracts {
    enum E { A, B, C, D }

    static String outcome(Runnable r) {
        try {
            r.run();
            return "ok";
        } catch (NullPointerException e) {
            return "NPE";
        } catch (UnsupportedOperationException e) {
            return "UOE";
        } catch (ClassCastException e) {
            return "CCE";
        } catch (IllegalStateException e) {
            return "ISE";
        } catch (IllegalArgumentException e) {
            return "IAE";
        }
    }

    static void show(String label, Supplier<Object> call) {
        try {
            System.out.println(label + ": " + call.get());
        } catch (RuntimeException e) {
            System.out.println(label + ": " + e.getClass().getSimpleName());
        }
    }

    static void statistics() {
        LongSummaryStatistics a = new LongSummaryStatistics(2, 1, 3, 7);
        a.combine(new LongSummaryStatistics(3, 0, 5, 15));
        System.out.println("long combine: " + a.getCount() + " " + a.getSum() + " " + a.getMin() + " " + a.getMax() + " " + a.getAverage());
        IntSummaryStatistics b = new IntSummaryStatistics(2, 1, 3, 7);
        b.combine(new IntSummaryStatistics(3, 0, 5, 15));
        System.out.println("int combine: " + b.getCount() + " " + b.getSum() + " " + b.getMin() + " " + b.getMax() + " " + b.getAverage());
        DoubleSummaryStatistics c = new DoubleSummaryStatistics(2, 1, 3, 7);
        c.combine(new DoubleSummaryStatistics(3, 0, 5, 15));
        System.out.println("double combine: " + c.getCount() + " " + c.getSum() + " " + c.getMin() + " " + c.getMax() + " " + c.getAverage());
        LongSummaryStatistics d = new LongSummaryStatistics();
        d.combine(a);
        d.combine(new LongSummaryStatistics());
        System.out.println("long combine with empty: " + d.getCount() + " " + d.getSum() + " " + d.getMin() + " " + d.getMax());
        show("long combine null", () -> outcome(() -> new LongSummaryStatistics().combine(null)));
    }

    static void collection(String label, Supplier<Collection<Integer>> make, boolean filled) {
        collection(label, make, 0, filled ? 1 : 0);
    }

    static void collection(String label, Supplier<Collection<Integer>> make, int from, int to) {
        StringBuilder s = new StringBuilder();
        for (int pass = from; pass <= to; pass++) {
            int n = pass;
            s.append(" forEach ").append(outcome(() -> make(make, n).forEach(null)));
            s.append(" removeIf ").append(outcome(() -> make(make, n).removeIf(null)));
            s.append(" removeIf(none) ").append(outcome(() -> make(make, n).removeIf(x -> false)));
        }
        System.out.println(label + s);
    }

    static Collection<Integer> make(Supplier<Collection<Integer>> make, int elements) {
        Collection<Integer> c = make.get();
        if (elements > 0 && c.isEmpty()) {
            c.add(1);
        }
        return c;
    }

    static void list(String label, Supplier<List<Integer>> make) {
        System.out.println(label + " replaceAll " + outcome(() -> make.get().replaceAll(null))
                + " replaceAll(same) " + outcome(() -> make.get().replaceAll(x -> x))
                + " sort " + outcome(() -> make.get().sort(null))
                + " randomAccess " + (make.get() instanceof RandomAccess));
    }

    static List<Integer> two(List<Integer> l) {
        l.add(2);
        l.add(1);
        return l;
    }

    static void nullArguments() {
        collection("ArrayList", ArrayList::new, true);
        collection("LinkedList", LinkedList::new, true);
        collection("Vector", Vector::new, true);
        collection("Stack", Stack::new, true);
        collection("ArrayDeque", ArrayDeque::new, true);
        collection("PriorityQueue", PriorityQueue::new, true);
        collection("HashSet", HashSet::new, true);
        collection("LinkedHashSet", LinkedHashSet::new, true);
        collection("TreeSet", TreeSet::new, true);
        collection("tailSet", () -> new TreeSet<Integer>().tailSet(0), true);
        collection("HashMap keySet", () -> new HashMap<Integer, Integer>().keySet(), false);
        collection("TreeMap values", () -> new TreeMap<Integer, Integer>().values(), false);
        collection("List.of", () -> List.of(), false);
        collection("Set.of", () -> Set.of(), false);
        collection("emptyList", Collections::emptyList, false);
        collection("emptySet", Collections::emptySet, false);
        collection("singletonList", () -> Collections.singletonList(1), false);
        collection("singleton", () -> Collections.singleton(1), false);
        collection("unmodifiableList", () -> Collections.unmodifiableList(new ArrayList<>()), false);
        collection("unmodifiableSet", () -> Collections.unmodifiableSet(new HashSet<>()), false);
        collection("unmodifiableCollection", () -> Collections.unmodifiableCollection(new ArrayList<>()), false);
        collection("synchronizedList", () -> Collections.synchronizedList(new ArrayList<>()), true);
        collection("synchronizedSet", () -> Collections.synchronizedSet(new HashSet<>()), true);
        collection("synchronizedCollection", () -> Collections.synchronizedCollection(new ArrayList<>()), true);
        collection("subList", () -> new ArrayList<Integer>().subList(0, 0), true);
        collection("reversed", () -> new ArrayList<Integer>().reversed(), 1, 1);
        collection("reversed LinkedList", () -> new LinkedList<Integer>().reversed(), 1, 1);

        list("ArrayList", () -> two(new ArrayList<>()));
        list("empty ArrayList", ArrayList::new);
        list("LinkedList", () -> two(new LinkedList<>()));
        list("empty LinkedList", LinkedList::new);
        list("Vector", () -> two(new Vector<>()));
        list("subList", () -> two(new ArrayList<>()).subList(0, 1));
        list("reversed", () -> two(new ArrayList<>()).reversed());
        list("reversed LinkedList", () -> two(new LinkedList<>()).reversed());
        list("asList", () -> Arrays.asList(2, 1));
        list("List.of()", () -> List.of());
        list("List.of(1)", () -> List.of(1));
        list("List.of(1, 2)", () -> List.of(1, 2));
        list("List.of(1, 2, 3)", () -> List.of(1, 2, 3));
        list("emptyList", Collections::emptyList);
        list("singletonList", () -> Collections.singletonList(1));
        list("nCopies", () -> Collections.nCopies(2, 1));
        list("unmodifiableList empty", () -> Collections.unmodifiableList(new ArrayList<>()));
        list("unmodifiableList", () -> Collections.unmodifiableList(two(new ArrayList<>())));
        list("unmodifiableList of LinkedList", () -> Collections.unmodifiableList(two(new LinkedList<>())));
        list("synchronizedList", () -> Collections.synchronizedList(two(new ArrayList<>())));
        list("synchronizedList of LinkedList", () -> Collections.synchronizedList(two(new LinkedList<>())));
        list("checkedList", () -> Collections.checkedList(two(new ArrayList<>()), Integer.class));
    }

    static void map(String label, Supplier<Map<String, String>> make) {
        System.out.println(label
                + " forEach " + outcome(() -> make.get().forEach(null))
                + " replaceAll " + outcome(() -> make.get().replaceAll(null))
                + " computeIfAbsent " + outcome(() -> make.get().computeIfAbsent("z", null))
                + " computeIfPresent " + outcome(() -> make.get().computeIfPresent("z", null))
                + " compute " + outcome(() -> make.get().compute("z", null))
                + " merge(fn) " + outcome(() -> make.get().merge("z", "v", null))
                + " merge(value) " + outcome(() -> make.get().merge("z", null, (a, b) -> a)));
        System.out.println(label + " entrySet"
                + " contains(text) " + answer(() -> make.get().entrySet().contains("x"))
                + " remove(text) " + answer(() -> make.get().entrySet().remove("x"))
                + " contains(null) " + answer(() -> make.get().entrySet().contains(null))
                + " remove(null) " + answer(() -> make.get().entrySet().remove(null)));
    }

    static String answer(BooleanSupplier call) {
        boolean[] result = {false};
        String o = outcome(() -> result[0] = call.getAsBoolean());
        return o.equals("ok") ? String.valueOf(result[0]) : o;
    }

    static final class Backed extends AbstractMap<String, String> {
        final HashMap<String, String> h = new HashMap<>();

        public Set<Map.Entry<String, String>> entrySet() {
            return h.entrySet();
        }

        public String put(String k, String v) {
            return h.put(k, v);
        }
    }

    static Map<String, String> one(Map<String, String> m) {
        m.put("k", "v");
        return m;
    }

    static void hashtableMergeNullValue() {
        Hashtable<String, String> t = new Hashtable<>();
        t.put("k", "v");
        show("Hashtable merge null, absent", () -> t.merge("z", null, (a, b) -> a) + " " + t);
        show("Hashtable merge null, present", () -> t.merge("k", null, (a, b) -> a + "/" + b) + " " + t);
        show("Hashtable merge null, removing", () -> t.merge("k", null, (a, b) -> null) + " " + t);
        show("Hashtable merge null key", () -> t.merge(null, "v", (a, b) -> a) + " " + t);
    }

    static void maps() {
        map("HashMap", () -> one(new HashMap<>()));
        map("LinkedHashMap", () -> one(new LinkedHashMap<>()));
        map("TreeMap", () -> one(new TreeMap<>()));
        map("tailMap", () -> new TreeMap<>(Map.of("k", "v")).tailMap("a"));
        map("Hashtable", () -> one(new Hashtable<>()));
        map("IdentityHashMap", () -> one(new IdentityHashMap<>()));
        map("AbstractMap", () -> one(new Backed()));
        map("Map.of", () -> Map.of("k", "v"));
        map("emptyMap", Collections::emptyMap);
        map("singletonMap", () -> Collections.singletonMap("k", "v"));
        map("unmodifiableMap", () -> Collections.unmodifiableMap(one(new HashMap<>())));
        map("synchronizedMap", () -> Collections.synchronizedMap(one(new HashMap<>())));
    }

    @SuppressWarnings("unchecked")
    static <M extends Map<K, V>, K, V> void mapClone(String label, M original, Function<M, Object> clone, K key, V value) {
        original.keySet();
        original.values();
        original.entrySet();
        M copy = (M) clone.apply(original);
        copy.put(key, value);
        String seen = copy.keySet().size() + " " + copy.values().size() + " " + copy.entrySet().size();
        copy.entrySet().clear();
        System.out.println(label + " clone: views " + seen + ", after clearing them copy " + copy.size() + " original " + original.size());
    }

    @SuppressWarnings("unchecked")
    static <C extends Collection<Integer>> void clone(String label, C original, Function<C, Object> clone) {
        original.add(1);
        C copy = (C) clone.apply(original);
        copy.add(2);
        copy.remove(1);
        System.out.println(label + " clone: " + original + " " + copy);
    }

    static void clones() {
        mapClone("HashMap", new HashMap<>(Map.of(E.A, 1)), m -> m.clone(), E.B, 2);
        mapClone("LinkedHashMap", new LinkedHashMap<>(Map.of(E.A, 1)), m -> m.clone(), E.B, 2);
        mapClone("TreeMap", new TreeMap<>(Map.of(E.A, 1)), m -> m.clone(), E.B, 2);
        mapClone("EnumMap", new EnumMap<E, Integer>(Map.of(E.A, 1)), m -> m.clone(), E.B, 2);
        mapClone("Hashtable", new Hashtable<>(Map.of(E.A, 1)), m -> m.clone(), E.B, 2);
        mapClone("IdentityHashMap", new IdentityHashMap<>(Map.of(E.A, 1)), m -> m.clone(), E.B, 2);
        EnumMap<E, String> m = new EnumMap<>(E.class);
        m.put(E.A, "a");
        m.entrySet();
        EnumMap<E, String> c = m.clone();
        c.put(E.B, "b");
        m.put(E.C, "c");
        System.out.println("EnumMap clone entrySet: " + c.entrySet() + " original " + m.entrySet());
        clone("HashSet", new HashSet<>(), s -> s.clone());
        clone("LinkedHashSet", new LinkedHashSet<>(), s -> s.clone());
        clone("TreeSet", new TreeSet<>(), s -> s.clone());
        clone("reverse TreeSet", new TreeSet<Integer>(Collections.reverseOrder()), s -> s.clone());
        clone("ArrayList", new ArrayList<>(), s -> s.clone());
        clone("LinkedList", new LinkedList<>(), s -> s.clone());
        clone("Vector", new Vector<>(), s -> s.clone());
        clone("ArrayDeque", new ArrayDeque<>(), s -> s.clone());
        EnumSet<E> e = EnumSet.of(E.A);
        EnumSet<E> f = e.clone();
        f.add(E.B);
        System.out.println("EnumSet clone: " + e + " " + f);
    }

    static String codes(Object text) {
        StringBuilder s = new StringBuilder();
        for (char c : String.valueOf(text).toCharArray()) {
            s.append(c > ' ' && c < 0x7f ? String.valueOf(c) : "<" + (int) c + ">");
        }
        return s.toString();
    }

    static void properties() {
        String[] sources = {"k=é中", "中Ł= v", "a\u000bb=1", "a\u001cb=1", "a　b=1", "k\f=\fv", "k=a\\中"};
        for (String source : sources) {
            Properties p = new Properties();
            try {
                p.load(new StringReader(source));
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            for (Map.Entry<Object, Object> e : p.entrySet()) {
                System.out.println("load reader: " + codes(e.getKey()) + " | " + codes(e.getValue()));
            }
        }
        Properties p = new Properties();
        try {
            p.load(new ByteArrayInputStream(new byte[] {'k', '=', (byte) 0xe9, (byte) 0x85, (byte) 0xa0}));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        System.out.println("load stream: " + codes(p.getProperty("k")));
        Properties defaults = new Properties();
        defaults.setProperty("long", "01234567890123456789012345678901234567890123456789");
        new Properties(defaults).list(System.out);
        new Properties().list(System.out);
    }

    static void emptyAndNull() {
        EnumSet<Nothing> none = EnumSet.noneOf(Nothing.class);
        show("empty enum complement", () -> EnumSet.complementOf(none) + " " + EnumSet.complementOf(none).size() + " " + EnumSet.allOf(Nothing.class));
        for (int capacity : new int[] {0, -1, -5, Integer.MIN_VALUE, Integer.MAX_VALUE - 1, Integer.MAX_VALUE}) {
            try {
                ArrayDeque<String> d = new ArrayDeque<>(capacity);
                d.add("a");
                d.addFirst("b");
                System.out.println("deque capacity " + capacity + ": " + d);
            } catch (OutOfMemoryError e) {
                System.out.println("deque capacity " + capacity + ": " + e.getClass().getSimpleName() + " " + e.getMessage());
            }
        }
        show("deque from null", () -> new ArrayDeque<>(Arrays.asList((String) null, "x")));
        for (boolean descending : new boolean[] {false, true}) {
            ArrayDeque<String> d = new ArrayDeque<>(List.of("a", "b", "c"));
            Iterator<String> it = descending ? d.descendingIterator() : d.iterator();
            Iterator<String> fresh = descending ? d.descendingIterator() : d.iterator();
            it.next();
            d.clear();
            show("cleared hasNext", () -> it.hasNext() + " " + fresh.hasNext());
            show("cleared next", it::next);
            show("cleared fresh forEachRemaining", () -> {
                fresh.forEachRemaining(x -> System.out.println("saw " + x));
                return "done";
            });
        }
        Iterator<String> empty = new ArrayDeque<String>().iterator();
        show("empty deque next", empty::next);
    }

    static void checkedPutAll() {
        LinkedHashMap<String, String> source = new LinkedHashMap<>();
        source.put("zebra", "1");
        source.put("b", "2");
        source.put("a", "3");
        source.put(null, null);
        Map<String, String> target = new LinkedHashMap<>() {
            @Override
            public String put(String key, String value) {
                System.out.println("inner put " + key);
                return super.put(key, value);
            }
        };
        Map<String, String> checked = Collections.checkedMap(target, String.class, String.class);
        checked.putAll(source);
        System.out.println("checked putAll: " + checked);
        IdentityHashMap<String, String> same = new IdentityHashMap<>();
        same.put(new String("k"), "1");
        same.put(new String("k"), "1");
        Map<String, String> identity = Collections.checkedMap(new IdentityHashMap<>(), String.class, String.class);
        identity.putAll(same);
        System.out.println("checked putAll identity: " + identity.size());
        @SuppressWarnings({"unchecked", "rawtypes"})
        Map<String, Object> raw = (Map) Collections.checkedMap(new LinkedHashMap<String, String>(), String.class, String.class);
        Map<String, Object> bad = new LinkedHashMap<>();
        bad.put("ok", "1");
        bad.put("bad", 2);
        System.out.println("checked putAll bad: " + outcome(() -> raw.putAll(bad)) + " " + raw);
    }

    static void localeTags() {
        String[] tags = {"de-DE-1996", "de-DE-1abc", "ca-valencia", "sl-rozaj-1994", "sl-rozaj-biske-1994", "en-US-POSIX",
            "de-1996-1996", "de-DE-1996-abc", "de-DE-abc", "en-US-1ab", "en-US-12345", "en-US-abcdefghi",
            "en-US-abcde-toolongxx-fghij", "en-US-x-lvariant-POSIX", "en-US-x-lvariant-ab-cd", "en-US-posix-x-lvariant-ab",
            "und-x-lvariant-Q", "x-lvariant-Q"};
        for (String tag : tags) {
            Locale l = Locale.forLanguageTag(tag);
            System.out.println("tag " + tag + ": " + l + " [" + l.getVariant() + "] " + l.toLanguageTag());
        }
        String[] variants = {"1996", "POSIX", "ab", "abc", "1996_abcde", "abcde_ab", "ab_abcde", "rozaj_1994", "a-b",
            "abcde-fghij", "12345678", "123456789", "x", "_", "abcde_", "abcde__fghij", "a b", "1ab_c_defgh", "abcdefghi_abcde"};
        for (String variant : variants) {
            System.out.println("variant " + variant + ": " + Locale.of("en", "US", variant).toLanguageTag()
                    + " " + Locale.of("", "", variant).toLanguageTag());
        }
    }

    /** The three withdrawn language codes, and tags for parts that BCP 47 cannot spell. */
    static void localeParts() {
        String[] languages = {"", "en", "und", "iw", "IW", "in", "ji", "he", "x", "e1", "abcdefgh", "abcdefghi"};
        String[] countries = {"", "US", "001", "U", "USA", "1234", "NO"};
        String[] variants = {"", "NY", "abc", "abcde", "abcde_ab"};
        for (String language : languages) {
            for (String country : countries) {
                for (String variant : variants) {
                    Locale l = Locale.of(language, country, variant);
                    System.out.println("parts [" + language + "," + country + "," + variant + "] " + l + " "
                            + l.getLanguage() + " " + l.toLanguageTag());
                }
            }
        }
        System.out.println("nynorsk " + Locale.of("no", "NO", "NY").toLanguageTag() + " "
                + Locale.forLanguageTag("iw-IL") + " " + new Locale("in").equals(Locale.of("id")));
    }

    /**
     * An entry from iterating an unmodifiable map follows the map, and one from a method that
     * returns a single entry is a copy. Neither can be written.
     */
    static void unmodifiableEntries() {
        Map<String, String> hash = new HashMap<>(Map.of("a", "1"));
        Map<String, String> hashView = Collections.unmodifiableMap(hash);
        List<Map.Entry<String, String>> kept = new ArrayList<>();
        kept.add(hashView.entrySet().iterator().next());
        kept.add(hashView.entrySet().stream().toList().get(0));
        hashView.entrySet().forEach(kept::add);
        hashView.entrySet().spliterator().tryAdvance(kept::add);
        hashView.entrySet().spliterator().forEachRemaining(kept::add);
        kept.add(new ArrayList<>(hashView.entrySet()).get(0));
        hash.put("a", "2");
        showEntries("hash", kept);

        TreeMap<String, String> tree = new TreeMap<>(Map.of("a", "1", "b", "1"));
        NavigableMap<String, String> treeView = Collections.unmodifiableNavigableMap(tree);
        kept = new ArrayList<>(List.of(treeView.firstEntry(), treeView.lastEntry(), treeView.floorEntry("a"),
                treeView.higherEntry("a"), treeView.entrySet().iterator().next(),
                treeView.descendingMap().entrySet().iterator().next(),
                treeView.tailMap("a", true).entrySet().iterator().next()));
        tree.put("a", "2");
        tree.put("b", "2");
        showEntries("tree", kept);

        LinkedHashMap<String, String> linked = new LinkedHashMap<>();
        linked.put("a", "1");
        linked.put("b", "1");
        SequencedMap<String, String> linkedView = Collections.unmodifiableSequencedMap(linked);
        kept = new ArrayList<>(List.of(linkedView.firstEntry(), linkedView.lastEntry(),
                linkedView.sequencedEntrySet().getFirst(), linkedView.sequencedEntrySet().getLast(),
                linkedView.sequencedEntrySet().reversed().iterator().next(),
                linkedView.sequencedEntrySet().iterator().next()));
        linked.put("a", "2");
        linked.put("b", "2");
        showEntries("linked", kept);

        Map<String, String> nulls = new HashMap<>();
        nulls.put(null, null);
        showEntries("null", List.of(Collections.unmodifiableMap(nulls).entrySet().iterator().next()));
    }

    static void showEntries(String label, List<Map.Entry<String, String>> entries) {
        for (Map.Entry<String, String> e : entries) {
            System.out.println(label + " entry " + e + " " + e.getKey() + " " + e.getValue() + " " + e.hashCode() + " "
                    + e.equals(Map.entry("a", "2")) + " " + e.equals(e) + " " + e.equals(null) + " "
                    + outcome(() -> e.setValue("z")));
        }
    }

    static void duplicateKeys() {
        show("toMap duplicate", () -> message(() -> java.util.stream.Stream.of("aa", "bb", "ab")
                .collect(java.util.stream.Collectors.toMap(s -> s.charAt(0), s -> s))));
        show("toUnmodifiableMap duplicate", () -> message(() -> java.util.stream.Stream.of("aa", "bb", "ab")
                .collect(java.util.stream.Collectors.toUnmodifiableMap(s -> s.charAt(0), s -> s))));
    }

    static String message(Supplier<Object> call) {
        try {
            return "no exception " + call.get();
        } catch (IllegalStateException e) {
            return e.getMessage();
        }
    }

    /** An IdentityHashMap entry compares and hashes by identity, and the entry set removes it. */
    static void identityEntries() {
        String key = new String("a");
        String value = new String("1");
        IdentityHashMap<String, String> m = new IdentityHashMap<>();
        m.put(key, value);
        Map.Entry<String, String> e = m.entrySet().iterator().next();
        int identity = System.identityHashCode(key) ^ System.identityHashCode(value);
        System.out.println("identity entry " + e + " " + (e.hashCode() == identity) + " " + e.equals(Map.entry(key, value)) + " "
                + e.equals(Map.entry(new String("a"), value)) + " " + e.equals(Map.entry(key, new String("1"))) + " "
                + e.equals(null) + " " + (m.entrySet().hashCode() == m.hashCode()));
        Map.Entry<String, String> readOnly = Collections.unmodifiableMap(m).entrySet().iterator().next();
        System.out.println("identity read-only entry " + (readOnly.hashCode() == identity) + " "
                + readOnly.equals(Map.entry(new String("a"), new String("1"))) + " " + readOnly.equals(e));
        IdentityHashMap<String, String> other = new IdentityHashMap<>();
        other.put(new String("a"), value);
        Set<Map.Entry<String, String>> both = new HashSet<>();
        both.add(e);
        both.addAll(other.entrySet());
        System.out.println("identity sets " + both.size() + " " + m.entrySet().equals(other.entrySet()));
        System.out.println("identity remove copy " + m.entrySet().remove(Map.entry(new String("a"), value)) + " " + m.size());
        System.out.println("identity remove " + m.entrySet().remove(Map.entry(key, value)) + " " + m.size() + " "
                + m.containsKey(key));
        String[] keys = new String[40];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = "k" + i;
            m.put(keys[i], value);
        }
        for (int i = 0; i < keys.length; i += 3) {
            m.entrySet().remove(Map.entry(keys[i], value));
        }
        System.out.println("identity removeAll " + m.entrySet().removeAll(List.of(Map.entry(keys[1], value), Map.entry(keys[2], value)))
                + " " + m.size());
        StringBuilder left = new StringBuilder();
        for (String k : keys) {
            left.append(m.containsKey(k) ? '1' : '0');
        }
        System.out.println("identity left " + left);
        System.out.println("identity values remove " + m.values().remove(new String("1")) + " " + m.size() + " "
                + m.values().remove(value) + " " + m.size());
    }

    static void languageTags() {
        String[] tags = {"", "en_US", "en-US_x", "en-US-POSIX_x", "e", "1", "12", "e1", "abcdefgh", "abcdefghi", "en-USA", "zh-cmn",
            "zh-cmn-CN", "zh-cmn-yue-CN", "zh-abc-def-ghi", "zh-abc-def-ghi-jkl", "abcd-abc", "abcde-abc-US", "en-12", "en-123",
            "en-U1", "en-1a", "en-US-", "-en", "en--US", "und-US", "UND-us", "Und", "und-USA", "und-abc", "x", "-", "--", "X-LVARIANT-Q",
            "en US", " en", "en ", "\u00e9\u00e9", "en-\u00e9\u00e9", "en-Abc1", "en-US-Latn", "iw-IL", "in", "ji"};
        for (String tag : tags) {
            Locale l = Locale.forLanguageTag(tag);
            System.out.println("parse [" + tag.length() + " " + String.join(".", tag.split("[^ -~]")) + "] " + l.getLanguage().length()
                    + " " + l.getCountry().length() + " " + l.toLanguageTag() + " " + l.getVariant());
        }
    }

    enum Nothing {}

    public static void main(String[] args) {
        statistics();
        nullArguments();
        maps();
        hashtableMergeNullValue();
        clones();
        properties();
        emptyAndNull();
        checkedPutAll();
        localeTags();
        localeParts();
        unmodifiableEntries();
        duplicateKeys();
        identityEntries();
        languageTags();
    }
}
