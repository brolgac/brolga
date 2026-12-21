import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * distinct() on elements that arrive reporting DISTINCT. The source here holds equal elements and
 * says it does not, so each line shows whether the stage before passes DISTINCT on.
 */
public class StreamDistinctSources {
    static Stream<Integer> objects() {
        Integer[] items = {1, 1, 2};
        return StreamSupport.stream(Spliterators.spliterator(items, Spliterator.DISTINCT | Spliterator.ORDERED), false);
    }

    static IntStream ints() {
        int[] items = {1, 1, 2};
        return StreamSupport.intStream(
                Spliterators.spliterator(items, Spliterator.DISTINCT | Spliterator.ORDERED), false);
    }

    static LongStream longs() {
        long[] items = {1, 1, 2};
        return StreamSupport.longStream(
                Spliterators.spliterator(items, Spliterator.DISTINCT | Spliterator.ORDERED), false);
    }

    static DoubleStream doubles() {
        double[] items = {1, 1, 2};
        return StreamSupport.doubleStream(
                Spliterators.spliterator(items, Spliterator.DISTINCT | Spliterator.ORDERED), false);
    }

    static void object(String label, Function<Stream<Integer>, Stream<?>> stage) {
        System.out.println(label + " " + stage.apply(objects()).distinct().toList());
    }

    static void intStage(String label, Function<IntStream, IntStream> stage) {
        System.out.println("int " + label + " " + Arrays.toString(stage.apply(ints()).distinct().toArray()));
    }

    static void longStage(String label, Function<LongStream, LongStream> stage) {
        System.out.println("long " + label + " " + Arrays.toString(stage.apply(longs()).distinct().toArray()));
    }

    static void doubleStage(String label, Function<DoubleStream, DoubleStream> stage) {
        System.out.println("double " + label + " " + Arrays.toString(stage.apply(doubles()).distinct().toArray()));
    }

    static void set(String label, Supplier<Set<String>> set) {
        System.out.println(label + " " + set.get().stream().distinct().toList() + " " + set.get().stream().distinct().count()
                + " " + set.get().parallelStream().distinct().toList()
                + " " + set.get().stream().filter(s -> true).sorted().distinct().toList()
                + " " + set.get().stream().map(s -> s).distinct().toList());
        StringBuilder peeked = new StringBuilder();
        long n = set.get().stream().distinct().peek(peeked::append).count();
        System.out.println("  " + n + " " + peeked);
    }

    public static void main(String[] args) {
        object("source", s -> s);
        object("filter", s -> s.filter(x -> true));
        object("peek", s -> s.peek(x -> { }));
        object("map", s -> s.map(x -> x));
        object("flatMap", s -> s.flatMap(Stream::of));
        object("mapMulti", s -> s.mapMulti((x, sink) -> sink.accept(x)));
        object("sorted", s -> s.sorted());
        object("sorted by", s -> s.sorted(Comparator.reverseOrder()));
        object("limit", s -> s.limit(5));
        object("skip", s -> s.skip(0));
        object("takeWhile", s -> s.takeWhile(x -> true));
        object("dropWhile", s -> s.dropWhile(x -> false));
        object("unordered", s -> s.unordered());
        object("parallel", s -> s.parallel());
        object("sequential", s -> s.sequential());
        object("onClose", s -> s.onClose(() -> { }));
        object("distinct", s -> s.distinct());
        object("concat", s -> Stream.concat(s, Stream.of()));
        object("mapToInt boxed", s -> s.mapToInt(x -> x).boxed());

        intStage("source", s -> s);
        intStage("filter", s -> s.filter(x -> true));
        intStage("peek", s -> s.peek(x -> { }));
        intStage("map", s -> s.map(x -> x));
        intStage("flatMap", s -> s.flatMap(IntStream::of));
        intStage("mapMulti", s -> s.mapMulti((x, sink) -> sink.accept(x)));
        intStage("sorted", s -> s.sorted());
        intStage("limit", s -> s.limit(5));
        intStage("skip", s -> s.skip(0));
        intStage("takeWhile", s -> s.takeWhile(x -> true));
        intStage("dropWhile", s -> s.dropWhile(x -> false));
        intStage("unordered", s -> s.unordered());
        intStage("distinct", s -> s.distinct());
        intStage("concat", s -> IntStream.concat(s, IntStream.empty()));
        System.out.println("int boxed " + ints().boxed().distinct().toList());
        System.out.println("int mapToObj " + ints().mapToObj(x -> x).distinct().toList());
        System.out.println("int asLong " + Arrays.toString(ints().asLongStream().distinct().toArray()));
        System.out.println("int asDouble " + Arrays.toString(ints().asDoubleStream().distinct().toArray()));
        System.out.println("int mapToLong " + Arrays.toString(ints().mapToLong(x -> x).distinct().toArray()));

        longStage("source", s -> s);
        longStage("filter", s -> s.filter(x -> true));
        longStage("peek", s -> s.peek(x -> { }));
        longStage("map", s -> s.map(x -> x));
        longStage("flatMap", s -> s.flatMap(LongStream::of));
        longStage("sorted", s -> s.sorted());
        longStage("limit", s -> s.limit(5));
        longStage("skip", s -> s.skip(0));
        longStage("takeWhile", s -> s.takeWhile(x -> true));
        longStage("dropWhile", s -> s.dropWhile(x -> false));
        System.out.println("long boxed " + longs().boxed().distinct().toList());
        System.out.println("long asDouble " + Arrays.toString(longs().asDoubleStream().distinct().toArray()));
        System.out.println("long mapToInt " + Arrays.toString(longs().mapToInt(x -> (int) x).distinct().toArray()));

        doubleStage("source", s -> s);
        doubleStage("filter", s -> s.filter(x -> true));
        doubleStage("peek", s -> s.peek(x -> { }));
        doubleStage("map", s -> s.map(x -> x));
        doubleStage("flatMap", s -> s.flatMap(DoubleStream::of));
        doubleStage("sorted", s -> s.sorted());
        doubleStage("limit", s -> s.limit(5));
        doubleStage("skip", s -> s.skip(0));
        doubleStage("takeWhile", s -> s.takeWhile(x -> true));
        doubleStage("dropWhile", s -> s.dropWhile(x -> false));
        System.out.println("double boxed " + doubles().boxed().distinct().toList());

        // Ranges and arrays report their own characteristics.
        System.out.println(IntStream.range(0, 3).asLongStream().distinct().count() + " "
                + LongStream.range(1L << 60, (1L << 60) + 3).asDoubleStream().distinct().count() + " "
                + LongStream.range(1L << 60, (1L << 60) + 3).mapToInt(x -> 0).distinct().count());
        System.out.println(Stream.of(1, 1).distinct().toList() + " " + Arrays.asList(1, 1).stream().distinct().toList()
                + " " + new ArrayList<>(List.of(1, 1)).stream().distinct().toList()
                + " " + new HashSet<>(List.of(1, 2)).stream().distinct().count());

        // Sets whose elements can be equal.
        String first = new String("b");
        String second = new String("b");
        set("TreeSet by identity", () -> {
            Set<String> s = new TreeSet<>((a, b) -> a == b ? 0 : 1);
            Collections.addAll(s, first, second);
            return s;
        });
        set("identity set", () -> {
            Set<String> s = Collections.newSetFromMap(new IdentityHashMap<>());
            Collections.addAll(s, first, second);
            return s;
        });
        set("IdentityHashMap keys", () -> {
            Map<String, Integer> m = new IdentityHashMap<>();
            m.put(first, 1);
            m.put(second, 2);
            return m.keySet();
        });
    }
}
