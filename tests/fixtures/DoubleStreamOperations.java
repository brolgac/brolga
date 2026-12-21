import java.util.*;
import java.util.stream.*;

/** DoubleStream's ordering, equality and summation, its statistics text, and the stages it shares with the other streams. */
public class DoubleStreamOperations {
    static void say(String s) { System.out.println(s); }

    static void section(String name, Runnable r) {
        say("== " + name);
        try { r.run(); } catch (RuntimeException e) { say("threw " + e.getClass().getName() + ": " + e.getMessage()); }
    }

    static final double NAN = Double.NaN, INF = Double.POSITIVE_INFINITY;

    public static void main(String[] a) {
        section("sorted", () -> say("got " + Arrays.toString(DoubleStream.of(2.5, NAN, -0.0, 0.0, -INF, 1, INF, -0.0).sorted().toArray())));
        section("distinct", () -> say("got " + Arrays.toString(DoubleStream.of(0.0, -0.0, NAN, Double.longBitsToDouble(0x7ff8000000000001L), 1, 1.0, 0.0).distinct().toArray())));
        section("max min", () -> say("max " + DoubleStream.of(1, NAN, 3).max() + " min " + DoubleStream.of(0.0, -0.0).min() + " max " + DoubleStream.of(-0.0, 0.0).max() + " max " + DoubleStream.of(-0.0, -0.0).max()));
        section("max min empty", () -> say("max " + DoubleStream.empty().max() + " min " + DoubleStream.of(-INF).min()));
        section("max min order", () -> say("max " + DoubleStream.of(0.0, -0.0).max() + " min " + DoubleStream.of(-0.0, 0.0).min() + " max " + DoubleStream.of(NAN, 1).max()));
        section("sum", () -> say("sum " + DoubleStream.of(0.1, 0.2, 0.3).sum() + " plain " + (0.1 + 0.2 + 0.3)));
        section("sum cancel", () -> say("sum " + DoubleStream.of(1e100, 1.0, -1e100).sum() + " " + DoubleStream.of(1e100, -1e100, 1.0).sum()));
        section("sum tenths", () -> say("sum " + DoubleStream.generate(() -> 0.1).limit(10).sum() + " plain " + plainTenths()));
        section("sum small", () -> say("sum " + DoubleStream.concat(DoubleStream.of(1.0), DoubleStream.generate(() -> 1e-16).limit(10)).sum()));
        section("sum infinite", () -> say("sum " + DoubleStream.of(INF, 1).sum() + " " + DoubleStream.of(INF, INF).sum() + " " + DoubleStream.of(1, -INF).sum() + " " + DoubleStream.of(INF, -INF).sum()));
        section("sum overflow", () -> say("sum " + DoubleStream.of(Double.MAX_VALUE, Double.MAX_VALUE).sum() + " back " + DoubleStream.of(Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE).sum()));
        section("sum NaN", () -> say("sum " + DoubleStream.of(1, NAN, 2).sum()));
        section("sum zeros", () -> say("sum " + DoubleStream.of(-0.0).sum() + " " + DoubleStream.of(-0.0, -0.0).sum() + " " + DoubleStream.empty().sum()));
        section("sum seeded", () -> { Random r = new Random(7); double[] v = new double[4000]; for (int i = 0; i < v.length; i++) v[i] = (r.nextDouble() - 0.5) * Math.pow(10, r.nextInt(30) - 15); say("sum " + DoubleStream.of(v).sum() + " average " + DoubleStream.of(v).average().getAsDouble() + " stats " + DoubleStream.of(v).summaryStatistics().getSum()); });
        section("average", () -> say("avg " + DoubleStream.of(1, 2).average() + " " + DoubleStream.of(1e100, 1.0, -1e100).average() + " empty " + DoubleStream.empty().average() + " inf " + DoubleStream.of(INF, 1).average()));
        section("summary", () -> say("sum " + DoubleStream.of(3, 1.5, 2).summaryStatistics()));
        section("summary empty", () -> say("sum " + DoubleStream.empty().summaryStatistics()));
        section("summary special", () -> say("sum " + DoubleStream.of(-0.0, NAN, 1).summaryStatistics() + " " + DoubleStream.of(INF, 1).summaryStatistics()));
        section("summary zeros", () -> say("sum " + DoubleStream.of(0.0, -0.0).summaryStatistics() + " " + DoubleStream.of(-0.0, 0.0).summaryStatistics()));
        section("summary accept", () -> { DoubleSummaryStatistics s = new DoubleSummaryStatistics(); s.accept(1e100); s.accept(1.0); s.accept(-1e100); say("sum " + s.getSum() + " avg " + s.getAverage()); });
        section("summary combine", () -> { DoubleSummaryStatistics s = new DoubleSummaryStatistics(); s.accept(1e100); DoubleSummaryStatistics t = new DoubleSummaryStatistics(); t.accept(1.0); t.accept(-1e100); s.combine(t); say("sum " + s.getSum() + " " + s); });
        section("summary combine tenths", () -> { DoubleSummaryStatistics s = new DoubleSummaryStatistics(); DoubleSummaryStatistics t = new DoubleSummaryStatistics(); for (int i = 0; i < 5; i++) { s.accept(0.1); t.accept(0.1); } s.combine(t); say("sum " + s.getSum()); });
        section("summary constructor", () -> say("got " + new DoubleSummaryStatistics(2, 1, 3, 4) + " " + new DoubleSummaryStatistics(0, 0, 0, 0)));
        section("summary constructor bad", () -> say("got " + new DoubleSummaryStatistics(2, 3, 1, 4)));
        section("summary text", () -> say("got " + DoubleStream.of(1e20, 1e-7, 123456.789).summaryStatistics()));
        section("reduce", () -> say("sum " + DoubleStream.of(0.1, 0.2, 0.3).reduce(0, Double::sum) + " max " + DoubleStream.of(1, 7, 3).reduce(Double::max)));
        section("count peek", () -> say("count " + DoubleStream.of(1, 2, 3).peek(x -> say("peek " + x)).count()));
        section("count map", () -> say("count " + DoubleStream.of(1, 2).map(x -> { say("map " + x); return x; }).count()));
        section("count filter", () -> say("count " + DoubleStream.of(1, 2).filter(x -> { say("test " + x); return true; }).count()));
        section("iterate", () -> DoubleStream.iterate(1, x -> { say("next " + x); return x / 2; }).limit(3).forEach(x -> say("each " + x)));
        section("iterate bounded", () -> say("got " + Arrays.toString(DoubleStream.iterate(1, x -> x < 10, x -> x * 3).toArray())));
        section("generate concat", () -> say("got " + Arrays.toString(DoubleStream.concat(DoubleStream.generate(() -> 0.5).limit(2), DoubleStream.of(1)).toArray())));
        section("builder", () -> { DoubleStream.Builder b = DoubleStream.builder(); b.add(1).add(2.5); say("got " + Arrays.toString(b.build().toArray())); b.add(3); });
        section("skip limit", () -> say("got " + Arrays.toString(DoubleStream.of(1, 2, 3, 4).peek(x -> say("peek " + x)).skip(1).limit(2).toArray())));
        section("takeWhile dropWhile", () -> say("take " + Arrays.toString(DoubleStream.of(1, 2, NAN, 1).takeWhile(x -> x < 3).toArray()) + " drop " + Arrays.toString(DoubleStream.of(1, 2, NAN, 1).dropWhile(x -> x < 3).toArray())));
        section("flatMap", () -> say("first " + DoubleStream.of(1, 2).flatMap(x -> DoubleStream.of(x, x / 10).peek(y -> say("inner " + y))).findFirst().getAsDouble()));
        section("mapMulti", () -> say("got " + Arrays.toString(DoubleStream.of(1, 2).mapMulti((x, sink) -> { sink.accept(x); sink.accept(-x); }).toArray())));
        section("matches", () -> say("any " + DoubleStream.of(1, NAN).anyMatch(Double::isNaN) + " all " + DoubleStream.of(NAN).allMatch(x -> x != x) + " none " + DoubleStream.of(0.0).noneMatch(x -> x == -0.0)));
        section("iterator", () -> { PrimitiveIterator.OfDouble it = DoubleStream.of(1, 2).peek(x -> say("peek " + x)).iterator(); say("made"); say("next " + it.nextDouble()); say("has " + it.hasNext()); });
        section("collect", () -> say("got " + DoubleStream.of(1, 2.5).collect(StringBuilder::new, (sb, x) -> sb.append(x).append(';'), StringBuilder::append)));
        section("find", () -> say("first " + DoubleStream.of(NAN, 1).findFirst() + " any " + DoubleStream.empty().findAny()));
        section("reuse", () -> { DoubleStream s = DoubleStream.of(1); s.sum(); s.average(); });
        section("close order", () -> { DoubleStream s = DoubleStream.of(1).onClose(() -> say("first")).onClose(() -> say("second")); s.close(); });
        section("Arrays.stream range", () -> say("got " + Arrays.toString(Arrays.stream(new double[] {1, 2, 3, 4}, 1, 3).toArray())));
        section("boxed", () -> say("got " + DoubleStream.of(1, -0.0, NAN).boxed().toList()));
        section("mapToObj", () -> say("got " + DoubleStream.of(1, 2).mapToObj(x -> "v" + x).toList()));
    }

    static double plainTenths() { double s = 0; for (int i = 0; i < 10; i++) s += 0.1; return s; }
}
