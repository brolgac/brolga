import java.util.*;
import java.util.stream.*;

/** Counting, closing, concat, iterators, argument checks and IntStream. */
public class StreamOperations {
    static void say(String s) { System.out.println(s); }

    static void section(String name, Runnable r) {
        say("== " + name);
        try { r.run(); } catch (RuntimeException e) { say("threw " + e.getClass().getName() + ": " + e.getMessage()); }
    }

    public static void main(String[] a) {
        section("count limit sized", () -> say("count " + Stream.of(1, 2, 3, 4).peek(x -> say("peek " + x)).limit(2).count()));
        section("count skip sized", () -> say("count " + Stream.of(1, 2, 3, 4).peek(x -> say("peek " + x)).skip(1).count()));
        section("count sorted sized", () -> say("count " + Stream.of(3, 1, 2).peek(x -> say("peek " + x)).sorted().count()));
        section("count distinct", () -> say("count " + Stream.of(1, 1, 2).peek(x -> say("peek " + x)).distinct().count()));
        section("count flatMap", () -> say("count " + Stream.of(1, 2).flatMap(x -> Stream.of(x, x)).peek(x -> say("peek " + x)).count()));
        section("count arraylist peek", () -> say("count " + new ArrayList<>(List.of(1, 2)).stream().peek(x -> say("peek " + x)).count()));
        section("count hashset peek", () -> say("count " + new HashSet<>(List.of(1, 2)).stream().peek(x -> say("peek " + x)).count()));
        section("count range peek", () -> say("count " + IntStream.range(0, 3).peek(x -> say("peek " + x)).count()));
        section("count range map", () -> say("count " + IntStream.range(0, 3).map(x -> { say("map " + x); return x; }).count()));
        section("count range boxed", () -> say("count " + IntStream.range(0, 3).boxed().peek(x -> say("peek " + x)).count()));
        section("count mapToInt", () -> say("count " + Stream.of("a", "b").mapToInt(s -> { say("len " + s); return 1; }).count()));
        section("count limit then map unsized", () -> say("count " + Stream.generate(() -> 1).limit(2).peek(x -> say("peek " + x)).count()));
        section("count sorted unsized", () -> say("count " + Stream.iterate(3, x -> x - 1).limit(3).sorted().peek(x -> say("peek " + x)).count()));
        section("count concat", () -> say("count " + Stream.concat(Stream.of(1), Stream.of(2)).peek(x -> say("peek " + x)).count()));
        section("count empty peek", () -> say("count " + Stream.empty().peek(x -> say("peek " + x)).count()));
        section("count of single", () -> say("count " + Stream.of(1).peek(x -> say("peek " + x)).count()));
        section("count chars", () -> say("count " + "abc".chars().peek(x -> say("peek " + x)).count()));
        section("count arrays stream", () -> say("count " + Arrays.stream(new Integer[] {1, 2}).peek(x -> say("peek " + x)).count()));
        section("onClose after terminal", () -> { Stream<Integer> s = Stream.of(1); s.count(); s.onClose(() -> say("h")); say("ok"); });
        section("onClose same object", () -> { Stream<Integer> s = Stream.of(1); say("same " + (s.onClose(() -> {}) == s)); });
        section("onClose after close", () -> { Stream<Integer> s = Stream.of(1); s.close(); s.onClose(() -> say("h")); say("ok"); });
        section("close derived then source op", () -> { Stream<Integer> s = Stream.of(1); Stream<Integer> m = s.map(x -> x); m.close(); say("count " + s.count()); });
        section("close source then derived terminal", () -> { Stream<Integer> s = Stream.of(1); Stream<Integer> m = s.map(x -> x); s.close(); say("count " + m.count()); });
        section("close derived then derived terminal", () -> { Stream<Integer> s = Stream.of(1); Stream<Integer> m = s.map(x -> x); Stream<Integer> f = m.filter(x -> true); m.close(); say("count " + f.count()); });
        section("terminal does not close", () -> { Stream<Integer> s = Stream.of(1).onClose(() -> say("closed")); say("count " + s.count()); say("after"); });
        section("onClose suppressed", () -> { try { Stream.of(1).onClose(() -> { throw new IllegalStateException("a"); }).onClose(() -> { throw new IllegalArgumentException("b"); }).close(); } catch (IllegalStateException e) { say("caught " + e.getMessage() + " suppressed " + Arrays.toString(e.getSuppressed())); } });
        section("concat close", () -> Stream.concat(Stream.of(1).onClose(() -> say("close a")), Stream.of(2).onClose(() -> say("close b"))).onClose(() -> say("close c")).close());
        section("concat lazy", () -> { Stream<Integer> c = Stream.concat(Stream.of(1, 2).peek(x -> say("a " + x)), Stream.of(3).peek(x -> say("b " + x))); say("built"); say("first " + c.findFirst().get()); });
        section("concat used input", () -> { Stream<Integer> x = Stream.of(1); Stream.concat(x, Stream.of(2)); x.count(); });
        section("limit then sorted", () -> Stream.of(5, 4, 3, 2, 1).peek(x -> say("peek " + x)).limit(2).sorted().forEach(x -> say("each " + x)));
        section("sorted stable", () -> say("sorted " + Stream.of("bb", "a", "cc", "d").sorted(Comparator.comparing(String::length)).toList()));
        section("flatMap null inner", () -> say("got " + Stream.of(1, 2).flatMap(x -> x == 1 ? null : Stream.of(x)).toList()));
        section("flatMap used inner", () -> { Stream<Integer> inner = Stream.of(9); inner.count(); Stream.of(1).flatMap(x -> inner).toList(); });
        section("mapMulti", () -> say("got " + Stream.of(1, 2).<Integer>mapMulti((x, sink) -> { sink.accept(x); sink.accept(-x); }).toList()));
        section("reduce combiner", () -> say("r " + Stream.of(1, 2, 3).reduce(10, (acc, x) -> { say("acc " + acc + " " + x); return acc + x; }, (p, q) -> { say("combine"); return p + q; })));
        section("reduce empty", () -> say("r " + Stream.<Integer>empty().reduce((p, q) -> p + q)));
        section("reduce null result", () -> say("r " + Stream.of(1, 2).reduce((p, q) -> null)));
        section("findAny", () -> say("any " + Stream.of(5, 6).peek(x -> say("peek " + x)).findAny().get()));
        section("min null", () -> say("min " + Stream.of("a", null).min(Comparator.nullsFirst(Comparator.<String>naturalOrder()))));
        section("toArray generator", () -> say("arr " + Arrays.toString(Stream.of("x", "y").toArray(String[]::new))));
        section("toArray wrong size", () -> say("arr " + Arrays.toString(Stream.of("x", "y").toArray(n -> new String[1]))));
        section("toList null", () -> say("list " + Stream.of("x", null).toList()));
        section("int average", () -> say("avg " + IntStream.of(1, 2).average() + " empty " + IntStream.empty().average()));
        section("int summary", () -> say("sum " + IntStream.of(3, 1, 2).summaryStatistics()));
        section("int minmax empty", () -> say("min " + IntStream.empty().min() + " max " + IntStream.of(4, 9).max()));
        section("int sorted distinct", () -> say("got " + Arrays.toString(IntStream.of(3, 1, 3, 2).peek(x -> say("peek " + x)).distinct().sorted().toArray())));
        section("int iterate", () -> IntStream.iterate(1, x -> { say("next " + x); return x * 2; }).limit(3).forEach(x -> say("each " + x)));
        section("int range overflow", () -> say("count " + IntStream.rangeClosed(Integer.MAX_VALUE - 1, Integer.MAX_VALUE).count() + " sum " + IntStream.rangeClosed(Integer.MAX_VALUE - 1, Integer.MAX_VALUE).mapToObj(i -> (long) i).reduce(0L, Long::sum)));
        section("int range empty", () -> say("count " + IntStream.range(5, 1).count()));
        section("int boxed collect", () -> say("got " + IntStream.range(0, 3).boxed().collect(Collectors.toList())));
        section("int mapToObj", () -> say("got " + IntStream.range(0, 3).mapToObj(i -> "v" + i).toList()));
        section("int flatMap", () -> say("first " + IntStream.of(1, 2).flatMap(x -> IntStream.of(x, x * 10).peek(y -> say("inner " + y))).findFirst().getAsInt()));
        section("int iterator", () -> { PrimitiveIterator.OfInt it = IntStream.of(1, 2).peek(x -> say("peek " + x)).iterator(); say("made"); say("next " + it.nextInt()); });
        section("int collect", () -> say("got " + IntStream.of(1, 2).collect(StringBuilder::new, (sb, i) -> sb.append(i), StringBuilder::append)));
        section("int reuse", () -> { IntStream s = IntStream.of(1); s.sum(); s.sum(); });
        section("collect three-arg", () -> say("got " + Stream.of("a", "b").collect(ArrayList::new, ArrayList::add, ArrayList::addAll)));
        section("collect interleave", () -> say("got " + Stream.of(1, 2).peek(x -> say("peek " + x)).collect(Collector.of(() -> new ArrayList<Integer>(), (l, x) -> { say("acc " + x); l.add(x); }, (l, r) -> l))));
        section("iterator hasNext twice", () -> { Iterator<Integer> it = Stream.of(1).peek(x -> say("peek " + x)).iterator(); say("h " + it.hasNext()); say("h " + it.hasNext()); say("n " + it.next()); say("h " + it.hasNext()); });
        section("iterator sorted", () -> { Iterator<Integer> it = Stream.of(2, 1).peek(x -> say("peek " + x)).sorted().iterator(); say("made"); say("n " + it.next()); say("n " + it.next()); });
        section("spliterator", () -> { Spliterator<Integer> sp = Stream.of(1, 2).peek(x -> say("peek " + x)).spliterator(); say("made"); sp.tryAdvance(x -> say("adv " + x)); });
        section("unordered", () -> say("got " + Stream.of(1, 2).unordered().toList()));
        section("generate limit 0", () -> say("count " + Stream.generate(() -> { say("gen"); return 1; }).limit(0).toList()));
        section("skip beyond", () -> say("got " + Stream.of(1, 2).skip(5).toList()));
        section("limit negative", () -> Stream.of(1).limit(-1));
        section("skip negative", () -> Stream.of(1).skip(-1));
        section("map null arg", () -> Stream.of(1).map(null));
        section("forEach null arg used", () -> { Stream<Integer> s = Stream.of(1); try { s.forEach(null); } catch (NullPointerException e) { say("npe"); } s.count(); });
        section("filter null arg used", () -> { Stream<Integer> s = Stream.of(1); try { s.filter(null); } catch (NullPointerException e) { say("npe"); } say("count " + s.count()); });
        section("ofNullable", () -> say("got " + Stream.ofNullable(null).count() + " " + Stream.ofNullable(1).toList()));
        section("builder", () -> { Stream.Builder<Integer> b = Stream.builder(); b.add(1).add(2); Stream<Integer> s = b.build(); say("got " + s.toList()); try { b.add(3); } catch (IllegalStateException e) { say("add after build ISE"); } });
        section("bitset late binding", () -> { BitSet bs = new BitSet(); bs.set(1); IntStream s = bs.stream(); bs.set(3); say("got " + Arrays.toString(s.toArray())); });
        section("string lines lazy", () -> say("got " + "a\nb\nc".lines().peek(x -> say("peek " + x)).findFirst().get()));
        section("set stream order", () -> say("got " + new LinkedHashSet<>(List.of(3, 1, 2)).stream().map(x -> x * 2).toList()));
        section("map stream entries", () -> say("got " + new LinkedHashMap<>(Map.of(1, "a")).entrySet().stream().map(e -> e.getKey() + e.getValue()).toList()));
    }
}
