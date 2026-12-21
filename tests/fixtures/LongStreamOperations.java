import java.util.*;
import java.util.stream.*;

/** LongStream's sources, stages, terminal operations, counting shortcuts and use rules. */
public class LongStreamOperations {
    static void say(String s) { System.out.println(s); }

    static void section(String name, Runnable r) {
        say("== " + name);
        try { r.run(); } catch (RuntimeException e) { say("threw " + e.getClass().getName() + ": " + e.getMessage()); }
    }

    public static void main(String[] a) {
        section("range sum", () -> say("sum " + LongStream.range(0, 5).sum() + " closed " + LongStream.rangeClosed(1, 4).sum()));
        section("range empty", () -> say("count " + LongStream.range(5, 1).count() + " closed " + LongStream.rangeClosed(5, 4).count()));
        section("range past int", () -> say("count " + LongStream.range(0, 3_000_000_000L).count() + " first " + LongStream.range(4_000_000_000L, 5_000_000_000L).findFirst()));
        section("count range at long max", () -> say("count " + LongStream.range(0, Long.MAX_VALUE).peek(x -> { throw new IllegalStateException("traversed at " + x); }).count()));
        section("count range past long max", () -> say("count " + LongStream.range(-1, Long.MAX_VALUE).peek(x -> { throw new IllegalStateException("traversed at " + x); }).count()));
        section("count rangeClosed at long max", () -> say("count " + LongStream.rangeClosed(1, Long.MAX_VALUE).peek(x -> { throw new IllegalStateException("traversed at " + x); }).count()));
        section("count rangeClosed past long max", () -> say("count " + LongStream.rangeClosed(0, Long.MAX_VALUE).peek(x -> { throw new IllegalStateException("traversed at " + x); }).count()));
        section("count rangeClosed full", () -> say("count " + LongStream.rangeClosed(Long.MIN_VALUE, Long.MAX_VALUE).peek(x -> { throw new IllegalStateException("traversed at " + x); }).count()));
        section("rangeClosed top", () -> say("got " + Arrays.toString(LongStream.rangeClosed(Long.MAX_VALUE - 2, Long.MAX_VALUE).toArray())));
        section("range bottom", () -> say("got " + Arrays.toString(LongStream.range(Long.MIN_VALUE, Long.MIN_VALUE + 2).toArray())));
        section("range findFirst lazy", () -> say("got " + LongStream.range(0, Long.MAX_VALUE).filter(x -> x > 5).findFirst().getAsLong()));
        section("range skip walks", () -> say("got " + Arrays.toString(LongStream.range(0, 6).peek(x -> say("peek " + x)).skip(4).toArray())));
        section("range skip count", () -> say("count " + LongStream.range(0, 6).peek(x -> say("peek " + x)).skip(4).count()));
        section("count range peek", () -> say("count " + LongStream.range(0, 3).peek(x -> say("peek " + x)).count()));
        section("count range map", () -> say("count " + LongStream.range(0, 3).map(x -> { say("map " + x); return x; }).count()));
        section("count of filter", () -> say("count " + LongStream.of(1, 2, 3).filter(x -> { say("test " + x); return x > 1; }).count()));
        section("count limit sized", () -> say("count " + LongStream.of(1, 2, 3, 4).peek(x -> say("peek " + x)).limit(2).count()));
        section("count skip sized", () -> say("count " + LongStream.of(1, 2, 3, 4).peek(x -> say("peek " + x)).skip(1).count()));
        section("count sorted", () -> say("count " + LongStream.of(3, 1, 2).peek(x -> say("peek " + x)).sorted().count()));
        section("count boxed", () -> say("count " + LongStream.range(0, 3).boxed().peek(x -> say("peek " + x)).count()));
        section("sum overflow", () -> say("sum " + LongStream.of(Long.MAX_VALUE, 1).sum()));
        section("average", () -> say("avg " + LongStream.of(1, 2).average() + " empty " + LongStream.empty().average()));
        section("average overflow", () -> say("avg " + LongStream.of(Long.MAX_VALUE, Long.MAX_VALUE).average()));
        section("average big", () -> say("avg " + LongStream.of(Long.MAX_VALUE, 1).average() + " " + LongStream.of(9007199254740993L, 9007199254740993L).average()));
        section("summary", () -> say("sum " + LongStream.of(3, 1, 2).summaryStatistics()));
        section("summary empty", () -> say("sum " + LongStream.empty().summaryStatistics()));
        section("summary overflow", () -> say("sum " + LongStream.of(Long.MAX_VALUE, Long.MAX_VALUE).summaryStatistics()));
        section("minmax", () -> say("min " + LongStream.empty().min() + " max " + LongStream.of(4, 9, Long.MIN_VALUE).max() + " min " + LongStream.of(4, Long.MIN_VALUE).min()));
        section("sorted distinct", () -> say("got " + Arrays.toString(LongStream.of(3, 1, 3, Long.MIN_VALUE, 2).peek(x -> say("peek " + x)).distinct().sorted().toArray())));
        section("iterate", () -> LongStream.iterate(1, x -> { say("next " + x); return x * 3; }).limit(3).forEach(x -> say("each " + x)));
        section("iterate bounded", () -> say("got " + Arrays.toString(LongStream.iterate(1, x -> x < 100, x -> x * 10).toArray())));
        section("generate", () -> { long[] n = {0}; say("got " + Arrays.toString(LongStream.generate(() -> n[0]++).limit(3).toArray())); });
        section("concat", () -> say("got " + Arrays.toString(LongStream.concat(LongStream.of(1), LongStream.range(5, 7)).toArray()) + " count " + LongStream.concat(LongStream.range(0, 3_000_000_000L), LongStream.of(1)).count()));
        section("builder", () -> { LongStream.Builder b = LongStream.builder(); b.add(4).add(5); b.accept(6); say("got " + Arrays.toString(b.build().toArray())); b.accept(7); });
        section("reduce", () -> say("sum " + LongStream.of(1, 2, 3).reduce(10, Long::sum) + " max " + LongStream.of(1, 7, 3).reduce(Long::max) + " empty " + LongStream.empty().reduce(Long::max)));
        section("matches", () -> say("any " + LongStream.of(1, 2, 3).peek(x -> say("peek " + x)).anyMatch(x -> x == 2) + " all " + LongStream.empty().allMatch(x -> false) + " none " + LongStream.of(1).noneMatch(x -> x == 1)));
        section("takeWhile dropWhile", () -> say("take " + Arrays.toString(LongStream.of(1, 2, 5, 1).takeWhile(x -> x < 3).toArray()) + " drop " + Arrays.toString(LongStream.of(1, 2, 5, 1).dropWhile(x -> x < 3).toArray())));
        section("flatMap", () -> say("first " + LongStream.of(1, 2).flatMap(x -> LongStream.of(x, x * 10).peek(y -> say("inner " + y))).findFirst().getAsLong()));
        section("flatMap close", () -> say("got " + Arrays.toString(LongStream.of(1, 2).flatMap(x -> LongStream.of(x).onClose(() -> say("closed " + x))).toArray())));
        section("mapMulti", () -> say("got " + Arrays.toString(LongStream.of(1, 2).mapMulti((x, sink) -> { sink.accept(x); sink.accept(-x); }).toArray())));
        section("iterator", () -> { PrimitiveIterator.OfLong it = LongStream.of(1, 2).peek(x -> say("peek " + x)).iterator(); say("made"); say("next " + it.nextLong()); say("has " + it.hasNext()); });
        section("collect", () -> say("got " + LongStream.of(1, 2).collect(StringBuilder::new, (sb, i) -> sb.append(i), StringBuilder::append)));
        section("forEachOrdered", () -> LongStream.of(3, 1).forEachOrdered(x -> say("each " + x)));
        section("findAny empty", () -> say("got " + LongStream.empty().findAny() + " " + LongStream.of(8).findAny()));
        section("reuse", () -> { LongStream s = LongStream.of(1); s.sum(); s.sum(); });
        section("reuse stage", () -> { LongStream s = LongStream.of(1); s.map(x -> x); s.filter(x -> true); });
        section("close order", () -> { LongStream s = LongStream.of(1).onClose(() -> say("first")).onClose(() -> say("second")); s.close(); s.close(); });
        section("closed source", () -> { LongStream s = LongStream.of(1); LongStream t = s.map(x -> x); s.close(); t.sum(); });
        section("parallel flag", () -> say("par " + LongStream.of(1).parallel().isParallel() + " seq " + LongStream.of(1).parallel().sequential().isParallel()));
        section("limit negative", () -> LongStream.of(1).limit(-1));
        section("skip negative", () -> LongStream.of(1).skip(-1));
        section("null mapper", () -> LongStream.of(1).map(null));
        section("Arrays.stream range", () -> say("got " + Arrays.toString(Arrays.stream(new long[] {1, 2, 3, 4}, 1, 3).toArray())));
        section("Arrays.stream bad range", () -> Arrays.stream(new long[] {1, 2}, 1, 3));
        section("boxed toList", () -> say("got " + LongStream.range(0, 3).boxed().toList()));
        section("mapToObj", () -> say("got " + LongStream.range(0, 3).mapToObj(i -> "v" + i).toList()));
    }
}
