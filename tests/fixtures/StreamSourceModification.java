import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * What a stream over a LinkedList or a HashMap-family collection visits, and when it throws, if the
 * source changes mid-traversal. A set that grows skips toList and sorted, whose JVM sinks are sized.
 * Then the same behind flatMap and concat, and a grid of nested sources by terminal operation.
 */
public class StreamSourceModification {
    static void say(String s) { System.out.println(s); }

    /** Where the source's stream sits in the pipeline under test. */
    static UnaryOperator<Stream<Integer>> position = s -> s;

    static <C extends Collection<Integer>> void cases(String name, Supplier<C> make, Consumer<C> change) {
        cases(name, make, change, true);
    }

    static <C extends Collection<Integer>> void cases(String name, Supplier<C> make, Consumer<C> change, boolean sizedSinks) {
        String[] modes = {"forEach", "anyMatch", "findFirst after filter", "iterator", "count with peek", "toList", "sorted forEach", "limit"};
        for (String mode : modes) {
            if (!sizedSinks && (mode.equals("toList") || mode.equals("sorted forEach"))) {
                continue;
            }
            C c = make.get();
            int[] seen = {0};
            Consumer<Integer> visit = x -> {
                say("  each " + x);
                if (seen[0]++ == 1) change.accept(c);
            };
            say(name + " / " + mode);
            try {
                Stream<Integer> s = position.apply(c.stream());
                switch (mode) {
                    case "forEach" -> s.forEach(visit);
                    case "anyMatch" -> say("  -> " + s.anyMatch(x -> { visit.accept(x); return false; }));
                    case "findFirst after filter" -> say("  -> " + s.filter(x -> { visit.accept(x); return x > 1000; }).findFirst());
                    case "iterator" -> { Iterator<Integer> it = s.iterator(); while (it.hasNext()) visit.accept(it.next()); }
                    case "count with peek" -> say("  -> " + s.peek(visit).filter(x -> true).count());
                    case "toList" -> say("  -> " + s.peek(visit).toList());
                    case "sorted forEach" -> s.peek(visit).sorted().forEach(x -> say("  sorted " + x));
                    case "limit" -> say("  -> " + s.peek(visit).limit(4).toList());
                }
                say("  ok");
            } catch (RuntimeException e) {
                say("  threw " + e.getClass().getSimpleName());
            }
        }
    }

    static List<Integer> start() { return List.of(1, 2, 3, 4, 5, 6); }

    public static void main(String[] args) {
        cases("LinkedList add", () -> new LinkedList<>(start()), c -> c.add(99));
        cases("LinkedList remove last", () -> new LinkedList<>(start()), c -> c.removeLast());
        cases("LinkedList remove first", () -> new LinkedList<>(start()), c -> c.removeFirst());
        cases("LinkedList clear", () -> new LinkedList<>(start()), Collection::clear);
        cases("LinkedList set", () -> new LinkedList<>(start()), c -> c.set(4, 77));
        cases("HashSet add", () -> new HashSet<>(start()), c -> c.add(99), false);
        cases("HashSet add small", () -> new HashSet<>(start()), c -> c.add(7), false);
        cases("HashSet remove", () -> new HashSet<>(start()), c -> c.remove(5));
        cases("LinkedHashSet add", () -> new LinkedHashSet<>(start()), c -> c.add(99));
        cases("LinkedHashSet remove", () -> new LinkedHashSet<>(start()), c -> c.remove(5));
        Map<Integer, Integer> base = new HashMap<>();
        for (int i : start()) base.put(i, i * 10);
        cases("HashMap keySet put", () -> new HashMap<>(base).keySet(), c -> { });
        List<Map<Integer, Integer>> holder = new ArrayList<>(List.of(Map.of()));
        cases("HashMap values put", () -> { holder.set(0, new HashMap<>(base)); return holder.get(0).values(); }, c -> holder.get(0).put(99, 990));
        cases("HashMap values replace", () -> { holder.set(0, new HashMap<>(base)); return holder.get(0).values(); }, c -> holder.get(0).put(5, 555));
        cases("HashMap keySet remove", () -> { holder.set(0, new HashMap<>(base)); return holder.get(0).keySet(); }, c -> holder.get(0).remove(5));
        cases("LinkedHashMap keySet put", () -> { holder.set(0, new LinkedHashMap<>(base)); return holder.get(0).keySet(); }, c -> holder.get(0).put(99, 990));
        cases("LinkedHashMap access order get", () -> { holder.set(0, new LinkedHashMap<>(16, 0.75f, true)); holder.get(0).putAll(base); return holder.get(0).keySet(); }, c -> holder.get(0).get(1));
        removals();
        position = s -> Stream.of(0).flatMap(z -> s);
        nestedModification("flatMap of");
        position = s -> Stream.concat(s, Stream.of(100));
        nestedModification("concat first");
        position = s -> Stream.concat(Stream.of(100), s);
        nestedModification("concat second");
        nestedSources();
    }

    static void nestedModification(String where) {
        cases(where + " ArrayList add", () -> new ArrayList<>(start()), c -> c.add(99));
        cases(where + " LinkedList add", () -> new LinkedList<>(start()), c -> c.add(99));
        cases(where + " HashSet remove", () -> new HashSet<>(start()), c -> c.remove(5));
    }

    enum Letter { A, B, C }

    /** Every kind of source, nested, under each operation that can stop early and some that cannot. */
    static void nestedSources() {
        List<Integer> v = List.of(1, 2, 3);
        Map<Integer, Integer> hashed = new HashMap<>(Map.of(1, 1, 2, 2, 3, 3));
        Map<Integer, Integer> linked = new LinkedHashMap<>(hashed);
        Map<Integer, Integer> tree = new TreeMap<>(hashed);
        Map<String, Supplier<Stream<Integer>>> sources = new LinkedHashMap<>();
        sources.put("HashSet", new HashSet<>(v)::stream);
        sources.put("HashMap keys", hashed.keySet()::stream);
        sources.put("HashMap values", hashed.values()::stream);
        sources.put("HashMap entries", () -> hashed.entrySet().stream().map(Map.Entry::getKey));
        sources.put("LinkedHashSet", new LinkedHashSet<>(v)::stream);
        sources.put("LinkedHashMap keys", linked.keySet()::stream);
        sources.put("TreeSet", new TreeSet<>(v)::stream);
        sources.put("TreeMap values", tree.values()::stream);
        sources.put("LinkedList", new LinkedList<>(v)::stream);
        sources.put("ArrayList", new ArrayList<>(v)::stream);
        sources.put("ArrayDeque", new ArrayDeque<>(v)::stream);
        sources.put("PriorityQueue", new PriorityQueue<>(v)::stream);
        sources.put("Vector", new Vector<>(v)::stream);
        sources.put("List.of", v::stream);
        sources.put("Set.of", () -> Set.of(1).stream());
        sources.put("EnumSet", () -> EnumSet.allOf(Letter.class).stream().map(Letter::ordinal));
        sources.put("spliterator", () -> StreamSupport.stream(new ArrayList<>(v).spliterator(), false));
        sources.put("array spliterator", () -> StreamSupport.stream(Spliterators.spliterator(new Integer[] {1, 2, 3}, 0), false));
        sources.put("supplied spliterator", () -> StreamSupport.stream(() -> v.spliterator(), Spliterator.SIZED, false));
        sources.put("mapped HashSet", () -> new HashSet<>(v).stream().map(x -> x));
        sources.forEach((name, source) -> {
            grid(name + " flatMap", () -> Stream.of(0, 1).flatMap(z -> source.get()));
            grid(name + " concat", () -> Stream.concat(source.get(), source.get()));
            grid(name + " concat second", () -> Stream.concat(Stream.empty(), source.get()));
            grid(name + " flatMap in concat", () -> Stream.concat(Stream.of(0).flatMap(z -> source.get()), Stream.of(9)));
            grid(name + " flatMap in flatMap", () -> Stream.of(0).flatMap(z -> Stream.of(0).flatMap(w -> source.get())));
            grid(name + " concat in flatMap", () -> Stream.of(0).flatMap(z -> Stream.concat(source.get(), source.get())));
        });
        Supplier<IntStream> ints = () -> StreamSupport.intStream(Spliterators.spliterator(new int[] {1, 2, 3}, 0), false);
        Supplier<LongStream> longs = () -> StreamSupport.longStream(Spliterators.spliterator(new long[] {1, 2, 3}, 0), false);
        Supplier<DoubleStream> doubles = () -> StreamSupport.doubleStream(Spliterators.spliterator(new double[] {1, 2, 3}, 0), false);
        grid("int flatMap", () -> IntStream.of(0, 1).flatMap(z -> ints.get()).boxed());
        grid("int concat", () -> IntStream.concat(ints.get(), ints.get()).boxed());
        grid("flatMapToInt", () -> Stream.of(0, 1).flatMapToInt(z -> ints.get()).boxed());
        grid("long flatMap", () -> LongStream.of(0, 1).flatMap(z -> longs.get()).boxed());
        grid("long concat", () -> LongStream.concat(longs.get(), longs.get()).boxed());
        grid("flatMapToLong", () -> Stream.of(0, 1).flatMapToLong(z -> longs.get()).boxed());
        grid("double flatMap", () -> DoubleStream.of(0, 1).flatMap(z -> doubles.get()).boxed());
        grid("double concat", () -> DoubleStream.concat(doubles.get(), doubles.get()).boxed());
        grid("flatMapToDouble", () -> Stream.of(0, 1).flatMapToDouble(z -> doubles.get()).boxed());
        primitiveTerminals("int", () -> IntStream.of(0).flatMap(z -> ints.get()).findFirst().getAsInt()
                + " " + IntStream.concat(ints.get(), ints.get()).anyMatch(x -> x == 2)
                + " " + IntStream.concat(ints.get(), ints.get()).limit(2).iterator().next());
        primitiveTerminals("long", () -> LongStream.of(0).flatMap(z -> longs.get()).findFirst().getAsLong()
                + " " + LongStream.concat(longs.get(), longs.get()).anyMatch(x -> x == 2)
                + " " + LongStream.concat(longs.get(), longs.get()).limit(2).iterator().next());
        primitiveTerminals("double", () -> DoubleStream.of(0).flatMap(z -> doubles.get()).findFirst().getAsDouble()
                + " " + DoubleStream.concat(doubles.get(), doubles.get()).anyMatch(x -> x == 2)
                + " " + DoubleStream.concat(doubles.get(), doubles.get()).limit(2).iterator().next());
    }

    static String attempt(Supplier<Object> op) {
        try {
            return String.valueOf(op.get());
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName();
        }
    }

    static void primitiveTerminals(String name, Supplier<Object> op) {
        say(name + " terminals: " + attempt(op));
    }

    static void grid(String name, Supplier<Stream<?>> make) {
        List<Supplier<Object>> operations = List.of(
                () -> make.get().findFirst().isPresent(),
                () -> make.get().findAny().isPresent(),
                () -> make.get().anyMatch(x -> true),
                () -> make.get().allMatch(x -> false),
                () -> make.get().noneMatch(x -> true),
                () -> make.get().limit(1).toList().size(),
                () -> make.get().limit(4).count(),
                () -> make.get().takeWhile(x -> false).count(),
                () -> make.get().limit(2).iterator().next() != null,
                () -> make.get().limit(2).spliterator().tryAdvance(x -> { }),
                () -> make.get().sorted().findFirst().isPresent(),
                () -> make.get().toList().size(),
                () -> make.get().filter(x -> true).count());
        StringBuilder line = new StringBuilder(name + ":");
        for (Supplier<Object> op : operations) {
            line.append(' ').append(attempt(op));
        }
        say(line.toString());
    }

    /** Removing the element after the current one, or the current one, mid-traversal. */
    static void removals() {
        for (int victim : new int[] {2, 3, 6}) {
            LinkedList<Integer> l = new LinkedList<>(List.of(1, 2, 3, 4, 5, 6));
            say("LinkedList at 2 remove " + victim);
            try {
                l.stream().forEach(x -> { say("  each " + x); if (x != null && x == 2) l.remove(Integer.valueOf(victim)); });
                say("  ok");
            } catch (RuntimeException e) { say("  threw " + e.getClass().getSimpleName()); }
            HashMap<Integer, Integer> m = new HashMap<>();
            for (int i = 1; i <= 6; i++) m.put(i, i * 10);
            say("HashMap at 2 remove " + victim);
            try {
                m.keySet().stream().forEach(x -> { say("  each " + x); if (x == 2) m.remove(victim); });
                say("  ok");
            } catch (RuntimeException e) { say("  threw " + e.getClass().getSimpleName()); }
            HashMap<Integer, Integer> c = new HashMap<>();
            for (int i = 0; i < 40; i += 16) c.put(i, i);
            c.put(1, 1);
            say("HashMap colliding at 0 remove " + (victim == 2 ? 16 : victim == 3 ? 32 : 0));
            int gone = victim == 2 ? 16 : victim == 3 ? 32 : 0;
            try {
                c.entrySet().stream().forEach(e -> { say("  each " + e); if (e.getKey() == 0) c.remove(gone); });
                say("  ok");
            } catch (RuntimeException e) { say("  threw " + e.getClass().getSimpleName()); }
        }
        HashMap<Integer, Integer> g = new HashMap<>();
        for (int i = 1; i <= 12; i++) g.put(i, i);
        say("HashMap grows mid-stream");
        try {
            g.keySet().stream().forEach(x -> { say("  each " + x); if (x == 3) for (int i = 100; i < 110; i++) g.put(i, i); });
            say("  ok");
        } catch (RuntimeException e) { say("  threw " + e.getClass().getSimpleName()); }
    }
}
