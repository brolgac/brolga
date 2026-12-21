import java.util.*;
import java.util.stream.*;

/** Conversions between object, int, long and double streams: values, laziness, counting and closing across each bridge. */
public class PrimitiveStreamBridges {
    static void say(String s) { System.out.println(s); }

    static void section(String name, Runnable r) {
        say("== " + name);
        try { r.run(); } catch (RuntimeException e) { say("threw " + e.getClass().getName() + ": " + e.getMessage()); }
    }

    public static void main(String[] a) {
        section("Stream mapToLong", () -> say("sum " + Stream.of("a", "bb").mapToLong(s -> { say("len " + s); return s.length() * 3_000_000_000L; }).sum()));
        section("Stream mapToDouble", () -> say("sum " + Stream.of(0.1, 0.2, 0.3).mapToDouble(Double::doubleValue).sum()));
        section("Stream flatMapToLong", () -> say("got " + Arrays.toString(Stream.of(1, 2).flatMapToLong(x -> LongStream.of(x, -x).onClose(() -> say("closed " + x))).toArray())));
        section("Stream flatMapToDouble", () -> say("first " + Stream.of(1, 2).flatMapToDouble(x -> DoubleStream.of(x / 2.0).peek(y -> say("inner " + y))).findFirst()));
        section("Stream mapMultiToLong", () -> say("got " + Arrays.toString(Stream.of("ab", "c").mapMultiToLong((s, sink) -> s.chars().forEach(sink::accept)).toArray())));
        section("Stream mapMultiToDouble", () -> say("got " + Arrays.toString(Stream.of(1, 2).mapMultiToDouble((x, sink) -> { sink.accept(x); sink.accept(x + 0.5); }).toArray())));
        section("Stream mapToLong count", () -> say("count " + Stream.of("a", "b").mapToLong(s -> { say("map " + s); return 1; }).count()));
        section("Stream mapToDouble count", () -> say("count " + List.of(1, 2, 3).stream().mapToDouble(x -> { say("map " + x); return x; }).count()));
        section("IntStream asLongStream", () -> say("got " + Arrays.toString(IntStream.of(Integer.MAX_VALUE, -1).asLongStream().map(x -> x + 1).toArray())));
        section("IntStream asDoubleStream", () -> say("got " + Arrays.toString(IntStream.of(1, Integer.MIN_VALUE).asDoubleStream().map(x -> x / 2).toArray())));
        section("IntStream mapToLong", () -> say("got " + Arrays.toString(IntStream.of(1, 2).mapToLong(x -> x * 5_000_000_000L).toArray())));
        section("IntStream mapToDouble", () -> say("got " + Arrays.toString(IntStream.of(1, 3).mapToDouble(x -> x / 4.0).toArray())));
        section("IntStream bridge count", () -> say("count " + IntStream.range(0, 3).peek(x -> say("peek " + x)).asLongStream().count() + " " + IntStream.range(0, 3).asDoubleStream().peek(x -> say("after " + x)).count()));
        section("IntStream mapToLong count", () -> say("count " + IntStream.range(0, 2).mapToLong(x -> { say("map " + x); return x; }).count()));
        section("LongStream asDoubleStream", () -> say("got " + Arrays.toString(LongStream.of(9007199254740993L, Long.MAX_VALUE, Long.MIN_VALUE).asDoubleStream().toArray())));
        section("LongStream mapToInt", () -> say("got " + Arrays.toString(LongStream.of(1L << 32 | 5, -1).mapToInt(x -> (int) x).toArray())));
        section("LongStream mapToDouble", () -> say("got " + Arrays.toString(LongStream.of(3).mapToDouble(x -> x / 2.0).toArray())));
        section("LongStream mapToObj boxed", () -> say("got " + LongStream.range(0, 2).mapToObj(Long::toHexString).toList() + " " + LongStream.of(5).boxed().map(Object::getClass).toList()));
        section("DoubleStream mapToInt", () -> say("got " + Arrays.toString(DoubleStream.of(1.9, -1.9, Double.NaN, 1e10, -1e10).mapToInt(x -> (int) x).toArray())));
        section("DoubleStream mapToLong", () -> say("got " + Arrays.toString(DoubleStream.of(1.9, Double.NaN, 1e19, Double.NEGATIVE_INFINITY).mapToLong(x -> (long) x).toArray())));
        section("DoubleStream boxed", () -> say("got " + DoubleStream.of(2).boxed().map(Object::getClass).toList()));
        section("bridge laziness", () -> say("first " + Stream.iterate(1, x -> x + 1).peek(x -> say("obj " + x)).mapToLong(x -> x).asDoubleStream().filter(x -> x > 2).findFirst()));
        section("bridge close", () -> { LongStream s = Stream.of(1).onClose(() -> say("obj closed")).mapToLong(x -> x).onClose(() -> say("long closed")); DoubleStream d = s.asDoubleStream().onClose(() -> say("double closed")); d.close(); });
        section("bridge reuse", () -> { IntStream s = IntStream.of(1); s.asLongStream(); s.asDoubleStream(); });
        section("bridge closed source", () -> { IntStream s = IntStream.of(1); LongStream l = s.asLongStream(); s.close(); l.sum(); });
        section("parallel through bridge", () -> say("par " + IntStream.of(1).parallel().asLongStream().isParallel() + " " + Stream.of(1).parallel().mapToDouble(x -> x).isParallel()));
        section("Arrays.stream long double", () -> say("got " + Arrays.stream(new long[] {4, 5}).sum() + " " + Arrays.stream(new double[] {0.1, 0.2, 0.3}).sum()));
        section("null mappers", () -> Stream.of(1).mapToLong(null));
        section("null mapper double", () -> IntStream.of(1).mapToDouble(null));
    }
}
