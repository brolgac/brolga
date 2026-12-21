import java.io.BufferedReader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.Spliterator;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.BaseStream;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * What a library stream's spliterator() reports: characteristics, estimate and comparator for
 * every source that is not a collection, after each intermediate operation, and over a
 * spliterator the program wrote.
 */
public class StreamSpliterators {
    static final Comparator<Integer> MINE = Comparator.naturalOrder();

    static String flags(Spliterator<?> s) {
        int c = s.characteristics();
        int[] bits = {Spliterator.ORDERED, Spliterator.DISTINCT, Spliterator.SORTED, Spliterator.SIZED,
                Spliterator.NONNULL, Spliterator.IMMUTABLE, Spliterator.CONCURRENT, Spliterator.SUBSIZED};
        String[] names = {"ORD", "DIS", "SOR", "SIZ", "NN", "IMM", "CON", "SUB"};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < bits.length; i++) {
            if ((c & bits[i]) != 0) {
                sb.append(names[i]).append(' ');
                c &= ~bits[i];
            }
        }
        return c == 0 ? sb.toString().trim() : sb + "+" + Integer.toHexString(c);
    }

    static String comparator(Spliterator<?> s) {
        try {
            Comparator<?> c = s.getComparator();
            return c == null ? "natural" : c == MINE ? "mine" : "other";
        } catch (IllegalStateException e) {
            return "none";
        }
    }

    static void show(String label, BaseStream<?, ?> stream) {
        Spliterator<?> s = stream.spliterator();
        System.out.println(label + " | " + flags(s) + " | " + s.estimateSize() + " | " + comparator(s));
    }

    /** For sources whose estimate is the JVM's own guess. */
    static void flagsOnly(String label, BaseStream<?, ?> stream) {
        Spliterator<?> s = stream.spliterator();
        System.out.println(label + " | " + flags(s) + " | " + comparator(s));
    }

    /** A spliterator that reports what it is told and logs how it is read. */
    static final class Source implements Spliterator<Integer> {
        final int characteristics;
        long estimate;
        int next;
        int end = 2;
        final List<String> log = new ArrayList<>();

        Source(int characteristics, long estimate) {
            this.characteristics = characteristics;
            this.estimate = estimate;
        }

        @Override
        public boolean tryAdvance(Consumer<? super Integer> action) {
            log.add("tryAdvance");
            if (next >= end) {
                return false;
            }
            estimate--;
            action.accept(next++);
            return true;
        }

        @Override
        public Spliterator<Integer> trySplit() {
            return null;
        }

        @Override
        public long estimateSize() {
            return estimate;
        }

        @Override
        public int characteristics() {
            return characteristics;
        }

        @Override
        public Comparator<? super Integer> getComparator() {
            if ((characteristics & SORTED) == 0) {
                throw new IllegalStateException();
            }
            return MINE;
        }
    }

    static void sources() {
        show("empty", Stream.empty());
        show("of none", Stream.of());
        show("of one", Stream.of(1));
        show("of two", Stream.of(1, 2));
        show("ofNullable", Stream.ofNullable(null));
        show("builder none", Stream.builder().build());
        show("builder one", Stream.builder().add(1).build());
        show("builder three", Stream.builder().add(1).add(2).add(3).build());
        show("Arrays.stream", Arrays.stream(new Integer[] {1, 2}));
        show("Arrays.stream range", Arrays.stream(new Integer[] {1, 2}, 0, 1));
        show("iterate", Stream.iterate(1, x -> x + 1));
        show("iterate bounded", Stream.iterate(1, x -> x < 3, x -> x + 1));
        show("generate", Stream.generate(() -> 1));
        show("concat", Stream.concat(Stream.of(1), Stream.of(2, 3)));
        show("concat mapped", Stream.concat(Stream.of(1).map(x -> x), Stream.of(2)));
        show("concat filtered", Stream.concat(Stream.of(1).filter(x -> true), Stream.of(2)));
        show("concat empty", Stream.concat(Stream.empty(), Stream.of(1)));
        show("concat unknown", Stream.concat(Stream.iterate(1, x -> x), Stream.of(1)));
        show("concat estimates", Stream.concat(StreamSupport.stream(new Source(Spliterator.ORDERED, 9), false),
                Stream.of(1)));

        show("int empty", IntStream.empty());
        show("int of none", IntStream.of());
        show("int of one", IntStream.of(1));
        show("int of two", IntStream.of(1, 2));
        show("int builder one", IntStream.builder().add(1).build());
        show("int builder two", IntStream.builder().add(1).add(2).build());
        show("int Arrays.stream", Arrays.stream(new int[] {1, 2}));
        show("int Arrays.stream range", Arrays.stream(new int[] {1, 2}, 1, 2));
        show("range", IntStream.range(0, 3));
        show("range none", IntStream.range(3, 0));
        show("rangeClosed", IntStream.rangeClosed(0, 3));
        show("rangeClosed all", IntStream.rangeClosed(Integer.MIN_VALUE, Integer.MAX_VALUE));
        show("int iterate", IntStream.iterate(0, x -> x + 1));
        show("int generate", IntStream.generate(() -> 1));
        show("int concat", IntStream.concat(IntStream.range(0, 2), IntStream.range(0, 2)));

        show("long empty", LongStream.empty());
        show("long of two", LongStream.of(1, 2));
        show("long builder two", LongStream.builder().add(1).add(2).build());
        show("long Arrays.stream", Arrays.stream(new long[] {1, 2}, 0, 2));
        show("long range", LongStream.range(0, 3));
        show("long range none", LongStream.range(3, 0));
        show("long range long", LongStream.range(0, Long.MAX_VALUE));
        show("long range uncountable", LongStream.range(Long.MIN_VALUE, Long.MAX_VALUE));
        show("long iterate", LongStream.iterate(0, x -> x + 1));
        show("long generate", LongStream.generate(() -> 1));
        show("long concat", LongStream.concat(LongStream.range(0, 2), LongStream.of(5)));

        show("double empty", DoubleStream.empty());
        show("double of two", DoubleStream.of(1, 2));
        show("double builder two", DoubleStream.builder().add(1).add(2).build());
        show("double Arrays.stream", Arrays.stream(new double[] {1, 2}, 0, 2));
        show("double iterate", DoubleStream.iterate(0, x -> x + 1));
        show("double generate", DoubleStream.generate(() -> 1));
        show("double concat", DoubleStream.concat(DoubleStream.of(1), DoubleStream.of(5)));

        show("chars", "abc".chars());
        flagsOnly("string codePoints", "a\u4e00".codePoints());
        show("builder chars", new StringBuilder("abc").chars());
        CharSequence sequence = new CharSequence() {
            @Override
            public int length() {
                return 3;
            }

            @Override
            public char charAt(int index) {
                return 'a';
            }

            @Override
            public CharSequence subSequence(int start, int end) {
                return this;
            }
        };
        show("sequence chars", sequence.chars());
        show("sequence codePoints", sequence.codePoints());
        flagsOnly("lines", "a\nb".lines());
        show("splitAsStream", Pattern.compile(",").splitAsStream("a,b"));
        show("match results", Pattern.compile("a").matcher("aa").results());
        show("reader lines", new BufferedReader(new StringReader("a\nb")).lines());
        flagsOnly("bit set filtered", BitSet.valueOf(new long[] {5}).stream().filter(x -> true));
    }

    static void operations() {
        int all = Spliterator.ORDERED | Spliterator.DISTINCT | Spliterator.SORTED | Spliterator.SIZED
                | Spliterator.NONNULL | Spliterator.IMMUTABLE | Spliterator.SUBSIZED;
        int[] reported = {all, Spliterator.SIZED | Spliterator.SUBSIZED, Spliterator.SORTED | Spliterator.SIZED,
                Spliterator.ORDERED | Spliterator.SORTED, Spliterator.DISTINCT, Spliterator.ORDERED};
        for (int c : reported) {
            long estimate = (c & Spliterator.SIZED) != 0 ? 2 : 7;
            Supplier<Stream<Integer>> s = () -> StreamSupport.stream(new Source(c, estimate), false);
            System.out.println("over " + flags(new Source(c, estimate)));
            show("  none", s.get());
            show("  unordered", s.get().unordered());
            show("  parallel sequential", s.get().parallel().sequential());
            show("  map", s.get().map(x -> x));
            show("  filter", s.get().filter(x -> true));
            show("  peek", s.get().peek(x -> { }));
            show("  distinct", s.get().distinct());
            show("  sorted", s.get().sorted());
            show("  sorted by", s.get().sorted(MINE));
            show("  limit", s.get().limit(1));
            show("  limit past end", s.get().limit(20));
            show("  skip", s.get().skip(1));
            show("  takeWhile", s.get().takeWhile(x -> true));
            show("  dropWhile", s.get().dropWhile(x -> false));
            show("  flatMap", s.get().flatMap(Stream::of));
            show("  mapMulti", s.get().<Integer>mapMulti((x, sink) -> sink.accept(x)));
            show("  mapToInt", s.get().mapToInt(x -> x));
            show("  mapToLong", s.get().mapToLong(x -> x));
            show("  mapToDouble", s.get().mapToDouble(x -> x));
            show("  sorted map", s.get().sorted().map(x -> x));
            show("  sorted filter", s.get().sorted().filter(x -> true));
            show("  sorted peek", s.get().sorted().peek(x -> { }));
            show("  sorted limit", s.get().sorted().limit(1));
            show("  sorted skip", s.get().sorted().skip(1));
            show("  sorted distinct", s.get().sorted().distinct());
            show("  sorted unordered", s.get().sorted().unordered());
            show("  unordered sorted", s.get().unordered().sorted());
            show("  distinct map", s.get().distinct().map(x -> x));
            show("  distinct sorted", s.get().distinct().sorted());
            show("  map sorted", s.get().map(x -> x).sorted());
            show("  filter sorted", s.get().filter(x -> true).sorted());
        }
    }

    static void primitiveOperations() {
        Function<Supplier<IntStream>, Supplier<IntStream>> sortedInts = s -> () -> s.get().sorted();
        Supplier<IntStream> range = () -> IntStream.range(0, 3);
        Supplier<IntStream> sorted = sortedInts.apply(() -> IntStream.of(2, 1));
        for (Supplier<IntStream> s : List.of(range, sorted)) {
            show("int map", s.get().map(x -> x));
            show("int filter", s.get().filter(x -> true));
            show("int peek", s.get().peek(x -> { }));
            show("int distinct", s.get().distinct());
            show("int sorted", s.get().sorted());
            show("int limit", s.get().limit(1));
            show("int skip", s.get().skip(1));
            show("int unordered", s.get().unordered());
            show("int takeWhile", s.get().takeWhile(x -> true));
            show("int dropWhile", s.get().dropWhile(x -> false));
            show("int flatMap", s.get().flatMap(IntStream::of));
            show("int mapMulti", s.get().mapMulti((x, sink) -> sink.accept(x)));
            show("int boxed", s.get().boxed());
            show("int boxed map", s.get().boxed().map(x -> x));
            show("int mapToObj", s.get().mapToObj(x -> x));
            show("int mapToLong", s.get().mapToLong(x -> x));
            show("int mapToDouble", s.get().mapToDouble(x -> x));
            show("int asLongStream", s.get().asLongStream());
            show("int asDoubleStream", s.get().asDoubleStream());
        }
        show("long distinct", LongStream.range(0, 3).distinct());
        show("long sorted", LongStream.of(2, 1).sorted());
        show("long boxed", LongStream.range(0, 3).boxed());
        show("long map", LongStream.range(0, 3).map(x -> x));
        show("long mapToInt", LongStream.range(0, 3).mapToInt(x -> (int) x));
        show("long mapToDouble", LongStream.range(0, 3).mapToDouble(x -> x));
        show("long asDoubleStream", LongStream.range(0, 3).asDoubleStream());
        show("long flatMap", LongStream.range(0, 3).flatMap(LongStream::of));
        show("double distinct", DoubleStream.of(2, 1).distinct());
        show("double sorted", DoubleStream.of(2, 1).sorted());
        show("double boxed", DoubleStream.of(2, 1).boxed());
        show("double sorted boxed", DoubleStream.of(2, 1).sorted().boxed());
        show("double map", DoubleStream.of(2, 1).map(x -> x));
        show("double mapToObj", DoubleStream.of(2, 1).mapToObj(x -> x));
        show("double mapToInt", DoubleStream.of(2, 1).mapToInt(x -> (int) x));
        show("double mapToLong", DoubleStream.of(2, 1).mapToLong(x -> (long) x));
        show("double flatMap", DoubleStream.of(2, 1).flatMap(DoubleStream::of));
        show("obj flatMapToInt", Stream.of(1).flatMapToInt(x -> IntStream.of(x)));
        System.out.println("boxed order " + comparator(IntStream.range(0, 3).boxed().spliterator()));
    }

    static void overSpliterators() {
        Source source = new Source(Spliterator.SIZED, 2);
        System.out.println("same " + (StreamSupport.stream(source, false).spliterator() == source));
        System.out.println("same after onClose " + (StreamSupport.stream(source, false).onClose(() -> { })
                .parallel().sequential().spliterator() == source));
        Stream<Integer> used = StreamSupport.stream(source, false);
        used.spliterator();
        try {
            used.spliterator();
        } catch (IllegalStateException e) {
            System.out.println(e.getMessage());
        }

        Source grows = new Source(Spliterator.ORDERED, 9);
        Spliterator<Integer> direct = StreamSupport.stream(grows, false).spliterator();
        direct.forEachRemaining(x -> { });
        grows.end = 3;
        System.out.println("asked again " + direct.tryAdvance(x -> System.out.println("got " + x)));

        for (int c : new int[] {Spliterator.SIZED, Spliterator.ORDERED}) {
            Source mapped = new Source(c, c == Spliterator.SIZED ? 2 : 9);
            Spliterator<Integer> s = StreamSupport.stream(mapped, false).map(x -> x).spliterator();
            StringBuilder b = new StringBuilder("mapped " + s.estimateSize());
            while (s.tryAdvance(x -> b.append(" got ").append(x))) {
                b.append(" left ").append(s.estimateSize());
            }
            System.out.println(b.append(" end ").append(s.estimateSize()));
        }

        Spliterator<Integer> supplied = StreamSupport.stream(() -> {
            System.out.println("supplied");
            return new Source(Spliterator.ORDERED | Spliterator.SIZED, 2);
        }, Spliterator.SIZED, false).spliterator();
        System.out.println("made");
        System.out.println(flags(supplied) + " " + supplied.estimateSize() + " " + supplied.getExactSizeIfKnown());

        List<Integer> late = new ArrayList<>(List.of(1));
        Spliterator<Integer> lateSpliterator = late.stream().filter(x -> true).spliterator();
        late.add(2);
        System.out.println("late estimate " + lateSpliterator.estimateSize());
        show("flatMap estimate", Stream.of(1, 2, 3).flatMap(Stream::of));
    }

    public static void main(String[] args) {
        sources();
        operations();
        primitiveOperations();
        overSpliterators();
    }
}
