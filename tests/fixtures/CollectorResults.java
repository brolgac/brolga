import static java.util.stream.Collectors.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collector;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** What each collector of {@code Collectors} returns, throws and combines. */
public class CollectorResults {
    record Sale(String region, String rep, int units, long cents, double rate) {}

    static final List<Sale> SALES = List.of(
            new Sale("north", "ada", 3, 1_250L, 0.1),
            new Sale("south", "bo", 7, 9_000_000_000L, 0.2),
            new Sale("north", "cy", 7, 10L, 0.3),
            new Sale("east", "ada", 1, -5L, 1e16),
            new Sale("south", "dee", 2, 400L, -1e16),
            new Sale("north", "ada", 4, 77L, 1.0));

    static void line(Object value) {
        System.out.println(value);
    }

    static Stream<Sale> sales() {
        return SALES.stream();
    }

    public static void main(String[] args) {
        joiningForms();
        adapters();
        numbers();
        reductions();
        partitions();
        maps();
        teed();
        nested();
        empties();
        nullArguments();
        failures();
        characteristics();
        combiners();
        everyCombiner();
        mapCombiners();
        downstreamCombiners();
    }

    static void joiningForms() {
        line(sales().map(Sale::rep).collect(joining()));
        line(sales().map(Sale::rep).collect(joining(", ")));
        line(sales().map(Sale::rep).collect(joining(", ", "[", "]")));
        line(Stream.of("a", null, "").collect(joining("-", "<", ">")));
        line(Stream.of(new StringBuilder("x"), "y").collect(joining(new StringBuilder("+"))));
    }

    static void adapters() {
        line(sales().collect(mapping(Sale::rep, toList())));
        line(sales().collect(filtering(s -> s.units() > 3, mapping(Sale::rep, toList()))));
        line(sales().collect(
                flatMapping(s -> s.rep().length() > 2 ? Stream.of(s.rep(), s.region()) : null, toList())));
        line(Stream.of("a", "b").collect(
                flatMapping(x -> Stream.of(x, x).onClose(() -> line("closed " + x)), toList())));
        line(sales().collect(collectingAndThen(toList(), List::size)));
        line(sales().collect(collectingAndThen(counting(), n -> "count " + n)));
    }

    static void numbers() {
        line(sales().collect(counting()));
        line(sales().collect(summingInt(Sale::units)));
        line(sales().collect(summingLong(Sale::cents)));
        line(sales().collect(summingDouble(Sale::rate)));
        line(sales().collect(averagingInt(Sale::units)));
        line(sales().collect(averagingLong(Sale::cents)));
        line(sales().collect(averagingDouble(Sale::rate)));
        line(sales().collect(summarizingInt(Sale::units)));
        line(sales().collect(summarizingLong(Sale::cents)));
        line(sales().collect(summarizingDouble(Sale::rate)));
        line(Stream.of(Integer.MAX_VALUE, 1).collect(summingInt(x -> x)));
        line(Stream.of(Integer.MAX_VALUE, Integer.MAX_VALUE).collect(averagingInt(x -> x)));
        line(Stream.of(Long.MAX_VALUE, 1L).collect(summingLong(x -> x)));
        line(Stream.of(Long.MAX_VALUE, Long.MAX_VALUE).collect(averagingLong(x -> x)));
        double[][] hard = {
            {-0.0}, {1e16, 1, 1, 1, 1, -1e16}, {0.1, 0.2, 0.3}, {1, 1e100, 1, -1e100},
            {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE}, {Double.POSITIVE_INFINITY, 1},
            {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}, {Double.NaN, 1},
            {Double.MIN_VALUE, Double.MIN_VALUE},
        };
        for (double[] values : hard) {
            List<Double> boxed = new ArrayList<>();
            for (double v : values) {
                boxed.add(v);
            }
            line(boxed.stream().collect(summingDouble(x -> x)) + " "
                    + boxed.stream().collect(averagingDouble(x -> x)));
        }
        var random = new java.util.Random(7);
        List<Double> many = new ArrayList<>();
        for (int i = 0; i < 20_000; i++) {
            many.add((random.nextDouble() - 0.5) * Math.pow(10, random.nextInt(20)));
        }
        line(many.stream().collect(summingDouble(x -> x)));
        line(many.stream().collect(averagingDouble(x -> x)));
    }

    static void reductions() {
        Comparator<Sale> byUnits = Comparator.comparingInt(Sale::units);
        line(sales().collect(minBy(byUnits)));
        line(sales().collect(maxBy(byUnits)));
        line(Stream.of((String) null).collect(minBy(Comparator.nullsFirst(Comparator.<String>naturalOrder()))));
        line(Stream.of("a", "b", "c").collect(reducing("", (a, b) -> a + b)));
        line(Stream.of("a", "b", "c").collect(reducing((a, b) -> "(" + a + b + ")")));
        line(sales().collect(reducing(100, Sale::units, Integer::sum)));
        line(Stream.of("a", "b").collect(reducing((a, b) -> null)));
        line(Stream.of("a", "b", "c").collect(reducing((a, b) -> b.equals("b") ? null : a + b)));
        line(Stream.of("a").collect(reducing(null, (a, b) -> a + b)));
    }

    static void partitions() {
        line(sales().collect(partitioningBy(s -> s.units() > 3, mapping(Sale::rep, toList()))));
        line(Stream.of(1, 2, 3, 4, 5).collect(partitioningBy(x -> x % 2 == 0)));
        line(sales().collect(partitioningBy(s -> s.cents() > 0, counting())));
        Map<Boolean, List<Integer>> allTrue = Stream.of(1).collect(partitioningBy(x -> true));
        line(allTrue + " " + allTrue.size() + " " + allTrue.get(false).isEmpty());
    }

    static void maps() {
        // A concurrent map's order is its own, so each is printed in key order.
        line(new TreeMap<>(sales().collect(groupingByConcurrent(Sale::region))));
        line(new TreeMap<>(sales().collect(groupingByConcurrent(Sale::rep, summingInt(Sale::units)))));
        var grouped = sales().collect(groupingByConcurrent(Sale::region, ConcurrentHashMap::new, counting()));
        line(new TreeMap<>(grouped) + " " + grouped.getClass().getName());
        line(new TreeMap<>(sales().map(Sale::rep).distinct().collect(toConcurrentMap(r -> r, String::length))));
        line(new TreeMap<>(sales().collect(toConcurrentMap(Sale::rep, Sale::units, Integer::sum))));
        var sorted = sales().collect(toConcurrentMap(Sale::region, Sale::rep, (a, b) -> a + "," + b, ConcurrentHashMap::new));
        line(new TreeMap<>(sorted));
        var merged = sales().collect(toUnmodifiableMap(Sale::region, Sale::units, Integer::sum));
        line(new TreeMap<>(merged));
        line(Stream.of("a", "a").collect(toUnmodifiableMap(x -> x, x -> x, (a, b) -> null)));
        attempt("put", () -> merged.put("west", 1));
        line(new TreeMap<>(sales().collect(groupingBy(Sale::region, counting()))));
        line(sales().map(Sale::rep).collect(toCollection(java.util.TreeSet::new)));
        line(new TreeMap<>(sales().map(Sale::rep).distinct().collect(toMap(r -> r, String::length))));
        line(sales().collect(toMap(Sale::region, Sale::units, Integer::sum, TreeMap::new)));
        line(sales().map(Sale::rep).collect(toUnmodifiableList()));
        line(sales().map(Sale::rep).collect(toUnmodifiableSet()).size());
        line(new TreeMap<>(sales().map(Sale::rep).distinct().collect(toUnmodifiableMap(r -> r, String::length))));
    }

    static void teed() {
        line(sales().collect(teeing(counting(), summingInt(Sale::units), (n, sum) -> sum + "/" + n)));
        line(sales().<String>map(Sale::rep).collect(teeing(toSet(), joining(), (set, text) -> set.size() + " " + text)));
        line(sales().collect(teeing(
                minBy(Comparator.comparing(Sale::cents)),
                maxBy(Comparator.comparing(Sale::cents)),
                (low, high) -> low.map(Sale::rep).orElse("?") + ".." + high.map(Sale::rep).orElse("?"))));
    }

    static void nested() {
        line(sales().collect(groupingBy(Sale::region, TreeMap::new,
                groupingBy(Sale::rep, TreeMap::new, summingInt(Sale::units)))));
        line(sales().collect(groupingBy(Sale::region, TreeMap::new,
                partitioningBy(s -> s.units() > 2,
                        filtering(s -> s.cents() > 0, mapping(Sale::rep, joining("|")))))));
        line(sales().collect(partitioningBy(s -> s.units() % 2 == 1,
                collectingAndThen(groupingBy(Sale::rep, TreeMap::new, counting()), TreeMap::firstKey))));
        line(sales().collect(groupingBy(Sale::rep, TreeMap::new,
                teeing(counting(), averagingInt(Sale::units), (n, avg) -> n + "@" + avg))));
    }

    static void empties() {
        line("[" + Stream.<String>empty().collect(joining()) + "]");
        line(Stream.<String>empty().collect(joining(",", "<", ">")));
        Stream<Integer> none = Stream.empty();
        line(none.collect(teeing(counting(), summingInt(x -> x), (a, b) -> a + " " + b)));
        line(Stream.<Integer>empty().collect(averagingInt(x -> x)));
        line(Stream.<Integer>empty().collect(averagingLong(x -> x)));
        line(Stream.<Integer>empty().collect(averagingDouble(x -> x)));
        line(Stream.<Integer>empty().collect(summingDouble(x -> x)));
        line(Stream.<Integer>empty().collect(summarizingInt(x -> x)));
        line(Stream.<Integer>empty().collect(summarizingLong(x -> x)));
        line(Stream.<Integer>empty().collect(summarizingDouble(x -> x)));
        line(Stream.<Integer>empty().collect(minBy(Comparator.<Integer>naturalOrder())));
        line(Stream.<Integer>empty().collect(reducing((a, b) -> a)));
        line(Stream.<Integer>empty().collect(reducing(9, (a, b) -> a)));
        line(Stream.<Integer>empty().collect(partitioningBy(x -> true)));
        line(Stream.<Integer>empty().collect(partitioningBy(x -> true, counting())));
        line(Stream.<Integer>empty().collect(groupingByConcurrent(x -> x)));
        line(Stream.<Integer>empty().collect(toUnmodifiableMap(x -> x, x -> x, (a, b) -> a)));
    }

    /** Whether a null argument throws when the collector is made, when it is used, or never. */
    static void nulls(String name, Supplier<Collector<Object, ?, ?>> make) {
        Collector<Object, ?, ?> collector;
        try {
            collector = make.get();
        } catch (NullPointerException e) {
            line(name + ": when made");
            return;
        }
        try {
            Stream.<Object>of("a", "b").collect(collector);
            line(name + ": never");
        } catch (NullPointerException e) {
            line(name + ": when used");
        }
    }

    @SuppressWarnings("unchecked")
    static void nullArguments() {
        java.util.function.Function<Object, Object> f = x -> x;
        java.util.function.Predicate<Object> p = x -> true;
        BinaryOperator<Object> op = (a, b) -> a;
        Collector<Object, ?, List<Object>> list = toList();
        nulls("joining delimiter", () -> (Collector) joining(null));
        nulls("joining prefix", () -> (Collector) joining(",", null, "]"));
        nulls("joining suffix", () -> (Collector) joining(",", "[", null));
        nulls("mapping f", () -> mapping(null, list));
        nulls("mapping downstream", () -> mapping(f, null));
        nulls("flatMapping f", () -> flatMapping(null, list));
        nulls("flatMapping downstream", () -> flatMapping(x -> Stream.of(x), null));
        nulls("filtering p", () -> filtering(null, list));
        nulls("filtering downstream", () -> filtering(p, null));
        nulls("collectingAndThen downstream", () -> collectingAndThen(null, f));
        nulls("collectingAndThen finisher", () -> collectingAndThen(list, null));
        nulls("minBy", () -> (Collector) minBy(null));
        nulls("maxBy", () -> (Collector) maxBy(null));
        nulls("summingInt", () -> (Collector) summingInt(null));
        nulls("summingLong", () -> (Collector) summingLong(null));
        nulls("summingDouble", () -> (Collector) summingDouble(null));
        nulls("averagingInt", () -> (Collector) averagingInt(null));
        nulls("averagingLong", () -> (Collector) averagingLong(null));
        nulls("averagingDouble", () -> (Collector) averagingDouble(null));
        nulls("summarizingInt", () -> (Collector) summarizingInt(null));
        nulls("summarizingLong", () -> (Collector) summarizingLong(null));
        nulls("summarizingDouble", () -> (Collector) summarizingDouble(null));
        nulls("reducing op", () -> (Collector) reducing((BinaryOperator<Object>) null));
        nulls("reducing identity op", () -> reducing("x", null));
        nulls("reducing null identity", () -> reducing(null, op));
        nulls("reducing mapper", () -> reducing("x", null, op));
        nulls("reducing mapped op", () -> reducing("x", f, null));
        nulls("groupingBy f", () -> (Collector) groupingBy(null));
        nulls("groupingByConcurrent f", () -> (Collector) groupingByConcurrent(null));
        nulls("groupingByConcurrent factory", () -> (Collector) groupingByConcurrent(
                f, (Supplier<java.util.concurrent.ConcurrentMap<Object, List<Object>>>) null, list));
        nulls("partitioningBy p", () -> (Collector) partitioningBy(null));
        nulls("partitioningBy downstream", () -> (Collector) partitioningBy(p, null));
        nulls("toMap merge", () -> (Collector) toMap(f, f, null));
        nulls("toUnmodifiableMap key", () -> (Collector) toUnmodifiableMap(null, f, op));
        nulls("toUnmodifiableMap value", () -> (Collector) toUnmodifiableMap(f, null, op));
        nulls("toUnmodifiableMap merge", () -> (Collector) toUnmodifiableMap(f, f, null));
        nulls("toConcurrentMap key", () -> (Collector) toConcurrentMap(null, f));
        nulls("toConcurrentMap value", () -> (Collector) toConcurrentMap(f, null));
        nulls("toConcurrentMap merge", () -> (Collector) toConcurrentMap(f, f, null));
        nulls("teeing first", () -> teeing(null, list, (a, b) -> a));
        nulls("teeing second", () -> teeing(list, null, (a, b) -> a));
        nulls("teeing merger", () -> teeing(list, list, null));
    }

    static void attempt(String name, Supplier<Object> run) {
        try {
            line(name + ": " + run.get());
        } catch (IllegalStateException e) {
            line(name + ": " + e.getMessage());
        } catch (NullPointerException e) {
            line(name + ": NullPointerException");
        } catch (UnsupportedOperationException e) {
            line(name + ": UnsupportedOperationException");
        }
    }

    static void failures() {
        attempt("toConcurrentMap duplicate", () -> sales().collect(toConcurrentMap(Sale::rep, Sale::units)));
        attempt("toConcurrentMap null key", () -> Stream.of("a").collect(toConcurrentMap(x -> null, x -> x)));
        attempt("toConcurrentMap null value", () -> Stream.of("a").collect(toConcurrentMap(x -> x, x -> null)));
        attempt("toConcurrentMap merged to null", () -> Stream.of("a", "a").collect(toConcurrentMap(x -> x, x -> x, (a, b) -> null)));
        attempt("toUnmodifiableMap null key", () -> Stream.of("a").collect(toUnmodifiableMap(x -> null, x -> x, (a, b) -> a)));
        attempt("toUnmodifiableMap null value", () -> Stream.of("a").collect(toUnmodifiableMap(x -> x, x -> null, (a, b) -> a)));
        attempt("groupingByConcurrent null key", () -> Stream.of("a").collect(groupingByConcurrent(x -> null)));
        attempt("maxBy null", () -> Stream.of("a", null).collect(maxBy(Comparator.<String>naturalOrder())));
    }

    static void show(String name, Collector<?, ?, ?> collector) {
        line(name + " " + collector.characteristics().stream().map(String::valueOf).sorted().toList());
    }

    static void characteristics() {
        java.util.function.Function<Object, Object> f = x -> x;
        BinaryOperator<Object> op = (a, b) -> a;
        Collector<Object, ?, List<Object>> list = toList();
        Collector<Object, ?, java.util.Set<Object>> set = toSet();
        show("joining()", joining());
        show("joining(d)", joining(","));
        show("joining(d,p,s)", joining(",", "[", "]"));
        show("mapping list", mapping(f, list));
        show("mapping set", mapping(f, set));
        show("flatMapping set", flatMapping(x -> Stream.of(x), set));
        show("filtering set", filtering(x -> true, set));
        show("collectingAndThen set", collectingAndThen(set, x -> x));
        show("collectingAndThen list", collectingAndThen(list, x -> x));
        show("counting", counting());
        show("minBy", minBy(Comparator.comparing(String::valueOf)));
        show("maxBy", maxBy(Comparator.comparing(String::valueOf)));
        show("summingInt", summingInt(x -> 1));
        show("summingLong", summingLong(x -> 1));
        show("summingDouble", summingDouble(x -> 1));
        show("averagingInt", averagingInt(x -> 1));
        show("averagingLong", averagingLong(x -> 1));
        show("averagingDouble", averagingDouble(x -> 1));
        show("summarizingInt", summarizingInt(x -> 1));
        show("summarizingLong", summarizingLong(x -> 1));
        show("summarizingDouble", summarizingDouble(x -> 1));
        show("reducing identity", reducing(0, op));
        show("reducing", reducing(op));
        show("reducing mapped", reducing(0, f, op));
        show("groupingByConcurrent", groupingByConcurrent(f));
        show("groupingByConcurrent counting", groupingByConcurrent(f, counting()));
        show("partitioningBy", partitioningBy(x -> true));
        show("partitioningBy set", partitioningBy(x -> true, set));
        show("partitioningBy counting", partitioningBy(x -> true, counting()));
        show("toUnmodifiableMap", toUnmodifiableMap(f, f, op));
        show("toConcurrentMap", toConcurrentMap(f, f));
        show("toConcurrentMap merge", toConcurrentMap(f, f, op));
        show("teeing lists", teeing(list, list, (a, b) -> a));
        show("teeing sets", teeing(set, set, (a, b) -> a));
        show("teeing set list", teeing(set, list, (a, b) -> a));
        show("teeing concurrent", teeing(toConcurrentMap(f, f), toConcurrentMap(f, f), (a, b) -> a));
    }

    /** Collects each run into its own container and merges them, as a parallel stream would. */
    static <T, A, R> R combined(List<? extends T> first, List<? extends T> second, Collector<T, A, R> collector) {
        A left = collector.supplier().get();
        A right = collector.supplier().get();
        first.forEach(item -> collector.accumulator().accept(left, item));
        second.forEach(item -> collector.accumulator().accept(right, item));
        return collector.finisher().apply(collector.combiner().apply(left, right));
    }

    static <T, A, R> R halves(List<T> items, Collector<T, A, R> collector) {
        int half = items.size() / 2;
        return combined(items.subList(0, half), items.subList(half, items.size()), collector);
    }

    static void combiners() {
        List<String> words = List.of("pear", "fig", "apple", "kiwi", "date");
        line(halves(List.<CharSequence>copyOf(words), joining(",", "<", ">")));
        line(halves(words, counting()));
        line(halves(words, summingInt(String::length)));
        line(halves(words, summingLong(String::length)));
        line(halves(words, summingDouble(String::length)));
        line(halves(words, averagingInt(String::length)));
        line(halves(words, averagingLong(String::length)));
        line(halves(words, averagingDouble(String::length)));
        line(halves(words, summarizingInt(String::length)));
        line(halves(words, summarizingLong(String::length)));
        line(halves(words, summarizingDouble(String::length)));
        line(halves(words, reducing("", (a, b) -> a + b)));
        line(halves(words, reducing((a, b) -> a + b)));
        line(halves(List.of("only"), reducing((a, b) -> a + b)));
        line(halves(words, minBy(Comparator.<String>naturalOrder())));
        line(halves(words, partitioningBy(w -> w.length() > 3)));
        line(halves(words, partitioningBy(w -> w.length() > 3, counting())));
        line(halves(words, mapping(String::toUpperCase, toList())));
        line(halves(words, filtering(w -> w.contains("i"), toList())));
        line(halves(words, teeing(counting(), summingInt(String::length), (n, s) -> n + ":" + s)));
    }

    static final List<String> FRUIT = List.of("pear", "fig", "apple", "kiwi", "plum", "date");

    /** The combined result with the cut at each end and in the middle, and with nothing at all. */
    static <R> void splits(String name, Collector<String, ?, R> collector, Function<? super R, ?> shown) {
        for (int cut : new int[] {0, 3, 6}) {
            attempt(name + " " + cut, () -> shown.apply(combined(FRUIT.subList(0, cut), FRUIT.subList(cut, 6), collector)));
        }
        attempt(name + " none", () -> shown.apply(combined(List.<String>of(), List.<String>of(), collector)));
    }

    static <R> void splits(String name, Collector<String, ?, R> collector) {
        splits(name, collector, result -> result);
    }

    static void everyCombiner() {
        Function<String, Character> initial = w -> w.charAt(0);
        Function<String, Integer> length = String::length;
        BinaryOperator<String> pair = (a, b) -> "(" + a + " " + b + ")";
        BinaryOperator<Integer> sum = Integer::sum;
        Comparator<String> natural = Comparator.naturalOrder();

        splits("toList", Collectors.<String>toList());
        splits("toUnmodifiableList", Collectors.<String>toUnmodifiableList());
        splits("toSet", Collectors.<String>toSet(), TreeSet::new);
        splits("toUnmodifiableSet", Collectors.<String>toUnmodifiableSet(), TreeSet::new);
        splits("toCollection", toCollection(ArrayDeque<String>::new), ArrayList::new);
        splits("joining", mapping(w -> (CharSequence) w, joining()));
        splits("joining d", mapping(w -> (CharSequence) w, joining(",")));
        splits("joining d p s", mapping(w -> (CharSequence) w, joining(",", "<", ">")));
        splits("mapping", mapping(String::toUpperCase, Collectors.<String>toList()));
        splits("flatMapping", flatMapping(w -> Stream.of(w, w), Collectors.<String>toList()));
        splits("filtering", filtering(w -> w.contains("i"), Collectors.<String>toList()));
        splits("collectingAndThen", collectingAndThen(Collectors.<String>toList(), List::size));
        splits("counting", counting());
        splits("minBy", minBy(natural));
        splits("maxBy", maxBy(natural));
        splits("summingInt", summingInt(String::length));
        splits("summingLong", summingLong(String::length));
        splits("summingDouble", summingDouble(String::length));
        splits("averagingInt", averagingInt(String::length));
        splits("averagingLong", averagingLong(String::length));
        splits("averagingDouble", averagingDouble(String::length));
        splits("summarizingInt", summarizingInt(String::length));
        splits("summarizingLong", summarizingLong(String::length));
        splits("summarizingDouble", summarizingDouble(String::length));
        splits("reducing identity", reducing("", pair));
        splits("reducing", reducing(pair));
        splits("reducing mapped", reducing(0, length, sum));
        splits("groupingBy", groupingBy(initial), TreeMap::new);
        splits("groupingBy downstream", groupingBy(initial, counting()), TreeMap::new);
        splits("groupingBy factory", groupingBy(initial, TreeMap::new, summingInt(String::length)));
        splits("groupingByConcurrent", groupingByConcurrent(initial), TreeMap::new);
        splits("groupingByConcurrent downstream", groupingByConcurrent(initial, counting()), TreeMap::new);
        splits("groupingByConcurrent factory",
                groupingByConcurrent(initial, ConcurrentHashMap::new, summingInt(String::length)), TreeMap::new);
        splits("partitioningBy", partitioningBy(w -> w.length() > 3));
        splits("partitioningBy downstream", partitioningBy(w -> w.length() > 3, counting()));
        splits("toMap", toMap(initial, length), TreeMap::new);
        splits("toMap merge", toMap(initial, Function.identity(), pair), TreeMap::new);
        splits("toMap factory", toMap(initial, Function.identity(), pair, TreeMap::new));
        splits("toUnmodifiableMap", toUnmodifiableMap(initial, length), TreeMap::new);
        splits("toUnmodifiableMap merge", toUnmodifiableMap(initial, Function.identity(), pair), TreeMap::new);
        splits("toConcurrentMap", toConcurrentMap(initial, length), TreeMap::new);
        splits("toConcurrentMap merge", toConcurrentMap(initial, Function.identity(), pair), TreeMap::new);
        splits("toConcurrentMap factory",
                toConcurrentMap(initial, Function.identity(), pair, ConcurrentHashMap::new), TreeMap::new);
        splits("teeing", teeing(groupingBy(initial, TreeMap::new, counting()), toMap(Function.identity(), length),
                (groups, lengths) -> groups + " " + new TreeMap<>(lengths)));
    }

    static void mapCombiners() {
        Function<String, Character> initial = w -> w.charAt(0);
        List<String> pear = List.of("pear");
        List<String> plum = List.of("plum", "date");
        BinaryOperator<String> pair = (a, b) -> "(" + a + " " + b + ")";

        // The message names the left value first.
        attempt("toMap clash", () -> combined(pear, plum, toMap(initial, w -> w)));
        attempt("toMap clash swapped", () -> combined(plum, pear, toMap(initial, w -> w)));
        attempt("toConcurrentMap clash", () -> combined(pear, plum, toConcurrentMap(initial, w -> w)));
        attempt("toUnmodifiableMap clash", () -> combined(pear, plum, toUnmodifiableMap(initial, w -> w)));
        attempt("toUnmodifiableMap clash swapped", () -> combined(plum, pear, toUnmodifiableMap(initial, w -> w)));
        attempt("groupingBy toMap clash",
                () -> combined(pear, plum, groupingBy(initial, toMap(String::length, w -> w))));

        // A merge that returns null removes the key.
        attempt("toMap merged away", () -> combined(pear, plum, toMap(initial, w -> w, (a, b) -> null)));
        attempt("toConcurrentMap merged away",
                () -> combined(pear, plum, toConcurrentMap(initial, w -> w, (a, b) -> null)));
        attempt("toUnmodifiableMap merged away",
                () -> combined(pear, plum, toUnmodifiableMap(initial, w -> w, (a, b) -> null)));

        // The factory's map keeps the left keys first, then the new ones.
        line(combined(FRUIT.subList(0, 3), FRUIT.subList(3, 6), toMap(initial, w -> w, pair, LinkedHashMap::new)));
        line(combined(FRUIT.subList(0, 3), FRUIT.subList(3, 6), groupingBy(initial, LinkedHashMap::new, toList())));
        line(combined(FRUIT.subList(0, 3), FRUIT.subList(3, 6),
                groupingBy(initial, TreeMap::new, groupingBy(String::length, TreeMap::new, toList()))));
        attempt("toUnmodifiableMap combined put",
                () -> combined(pear, List.of("date"), toUnmodifiableMap(initial, w -> w)).put('x', "y"));
    }

    /** A list collector whose combiner() returns, or refuses to return, what it was given. */
    record Lists(Supplier<BinaryOperator<List<String>>> made) implements Collector<String, List<String>, List<String>> {
        public Supplier<List<String>> supplier() {
            return ArrayList::new;
        }

        public BiConsumer<List<String>, String> accumulator() {
            return List::add;
        }

        public BinaryOperator<List<String>> combiner() {
            return made.get();
        }

        public Function<List<String>, List<String>> finisher() {
            return list -> list;
        }

        public Set<Collector.Characteristics> characteristics() {
            return Set.of();
        }
    }

    static void downstreamCombiners() {
        Function<String, Character> initial = w -> w.charAt(0);
        List<String> left = List.of("pear", "fig");
        List<String> right = List.of("plum", "date");

        // The map holds whatever container the downstream's combiner returns, and none for null.
        Lists reversed = new Lists(() -> (a, b) -> {
            List<String> both = new ArrayList<>(b);
            both.addAll(a);
            return both;
        });
        line(new TreeMap<>(combined(left, right, groupingBy(initial, reversed))));
        line(new TreeMap<>(combined(left, right, groupingBy(initial, new Lists(() -> (a, b) -> null)))));

        // groupingBy asks for the downstream's combiner when it is made.
        Lists refusing = new Lists(() -> {
            throw new UnsupportedOperationException();
        });
        attempt("groupingBy asks", () -> groupingBy(initial, refusing));
        attempt("groupingByConcurrent asks", () -> groupingByConcurrent(initial, refusing));
        Lists without = new Lists(() -> null);
        line(new TreeMap<>(Stream.of("pear", "fig").collect(groupingBy(initial, without))));
        attempt("groupingBy without a combiner", () -> combined(left, right, groupingBy(initial, without)));
    }
}
