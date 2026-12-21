import java.util.*;
import java.util.function.*;

/** Every interface in java.util.function, with its default and static methods. */
public class FunctionInterfaces {
    static void npe(String label, Runnable r) {
        try {
            r.run();
            System.out.println(label + ": no exception");
        } catch (NullPointerException e) {
            System.out.println(label + ": NPE");
        }
    }

    public static void main(String[] args) {
        int n = args.length + 3;
        StringBuilder log = new StringBuilder();

        BiPredicate<String, Integer> longer = (s, k) -> s.length() > k;
        System.out.println(longer.test("abcd", n) + " " + longer.negate().test("abcd", n) + " "
                + longer.and((s, k) -> s.startsWith("a")).test("abcd", n) + " "
                + longer.or((s, k) -> k == n).test("", n));
        BinaryOperator<String> min = BinaryOperator.minBy(Comparator.comparingInt(String::length));
        BinaryOperator<String> max = BinaryOperator.maxBy(Comparator.comparingInt(String::length));
        System.out.println(min.apply("ab", "cd") + " " + max.apply("ab", "cd") + " " + min.apply("xyz", "q")
                + " " + max.andThen(String::toUpperCase).apply("a", "bb"));
        BooleanSupplier bs = () -> n > 2;
        DoubleBinaryOperator dbo = (a, b) -> a / b;
        DoubleConsumer dc = d -> log.append("d").append(d);
        dc.andThen(d -> log.append("+")).accept(n / 2.0);
        DoubleFunction<String> df = d -> "D" + d;
        DoublePredicate dp = d -> d > 1;
        DoubleSupplier dsup = () -> n * 1.5;
        DoubleToIntFunction d2i = d -> (int) d;
        DoubleToLongFunction d2l = d -> (long) (d * 10);
        DoubleUnaryOperator du = d -> d * 2;
        System.out.println(bs.getAsBoolean() + " " + dbo.applyAsDouble(n, 2) + " " + df.apply(0.5) + " "
                + dp.test(n) + dp.negate().test(n) + dp.and(d -> d < 2).test(n) + dp.or(d -> d == 0).test(0) + " "
                + dsup.getAsDouble() + " " + d2i.applyAsInt(2.9) + " " + d2l.applyAsLong(-0.25) + " "
                + du.andThen(d -> d + 1).applyAsDouble(n) + " " + du.compose(d -> d + 1).applyAsDouble(n) + " "
                + DoubleUnaryOperator.identity().applyAsDouble(-0.0));
        IntBinaryOperator ibo = Math::max;
        IntConsumer ic = i -> log.append(" i").append(i);
        ic.andThen(i -> log.append("!")).accept(n);
        IntSupplier is = () -> n * n;
        IntPredicate ip = i -> i % 2 == 1;
        IntUnaryOperator iu = i -> i * 3;
        IntFunction<String> ifn = Integer::toBinaryString;
        IntToDoubleFunction i2d = i -> i / 4.0;
        IntToLongFunction i2l = i -> (long) i << 33;
        System.out.println(ibo.applyAsInt(n, 7) + " " + is.getAsInt() + " " + ip.test(n) + ip.negate().test(n)
                + ip.and(i -> i > 5).test(n) + ip.or(i -> i == 4).test(4) + " " + iu.andThen(i -> i + 1).applyAsInt(n)
                + " " + iu.compose(i -> i + 1).applyAsInt(n) + " " + IntUnaryOperator.identity().applyAsInt(n) + " "
                + ifn.apply(n) + " " + i2d.applyAsDouble(n) + " " + i2l.applyAsLong(n));
        LongBinaryOperator lbo = (a, b) -> a - b;
        LongConsumer lc = l -> log.append(" l").append(l);
        lc.andThen(l -> log.append("?")).accept(n * 1_000_000_000_000L);
        LongFunction<String> lf = Long::toHexString;
        LongPredicate lp = l -> l < 0;
        LongSupplier ls = () -> Long.MAX_VALUE - n;
        LongToDoubleFunction l2d = l -> l / 8.0;
        LongToIntFunction l2i = l -> (int) l;
        LongUnaryOperator lu = l -> -l;
        System.out.println(lbo.applyAsLong(n, 10) + " " + lf.apply(255L * n) + " " + lp.test(-n) + lp.negate().test(-n)
                + lp.and(l -> l > -5).test(-n) + lp.or(l -> l == 9).test(9) + " " + ls.getAsLong() + " "
                + l2d.applyAsDouble(n) + " " + l2i.applyAsInt(1L << 32 | n) + " " + lu.andThen(l -> l * 2).applyAsLong(n)
                + " " + lu.compose(l -> l + 1).applyAsLong(n) + " " + LongUnaryOperator.identity().applyAsLong(n));
        ObjDoubleConsumer<String> odc = (s, d) -> log.append(" ").append(s).append(d);
        ObjIntConsumer<String> oic = (s, i) -> log.append(" ").append(s).append(i);
        ObjLongConsumer<String> olc = (s, l) -> log.append(" ").append(s).append(l);
        odc.accept("od", 1.25);
        oic.accept("oi", n);
        olc.accept("ol", -n);
        ToDoubleBiFunction<String, Integer> tdb = (s, k) -> s.length() * 1.0 / k;
        ToIntBiFunction<String, Integer> tib = (s, k) -> s.length() + k;
        ToLongBiFunction<String, Integer> tlb = (s, k) -> (long) s.length() * k;
        ToDoubleFunction<String> tdf = String::length;
        ToIntFunction<String> tif = String::length;
        ToLongFunction<String> tlf = String::length;
        System.out.println(tdb.applyAsDouble("abc", n + 1) + " " + tib.applyAsInt("abc", n) + " " + tlb.applyAsLong("abc", n)
                + " " + tdf.applyAsDouble("xy") + " " + tif.applyAsInt("xyz") + " " + tlf.applyAsLong(""));
        BiFunction<Integer, Integer, Integer> add = Integer::sum;
        Function<Integer, String> show = i -> "<" + i + ">";
        Consumer<String> c = s -> log.append(" c").append(s);
        c.andThen(s -> log.append("#")).accept("x");
        Supplier<String> sup = () -> "s" + n;
        UnaryOperator<String> up = String::trim;
        Predicate<String> empty = String::isEmpty;
        System.out.println(add.andThen(show).apply(n, 2) + " " + show.compose((Integer i) -> i * 2).apply(n) + " "
                + show.andThen(String::length).apply(n) + " " + Function.<Integer>identity().apply(n) + " " + sup.get()
                + " " + up.apply(" t ") + "|" + UnaryOperator.<String>identity().apply("u") + " "
                + empty.negate().test("") + Predicate.not(empty).test("a") + Predicate.isEqual(null).test(null)
                + Predicate.isEqual("a").test("a") + Predicate.isEqual("a").test(null) + empty.and(s -> true).test("")
                + empty.or(s -> s.length() == n).test("abc"));
        System.out.println(log);

        npe("BiPredicate.and(null)", () -> longer.and(null));
        npe("BinaryOperator.minBy(null)", () -> BinaryOperator.minBy(null));
        npe("IntConsumer.andThen(null)", () -> ic.andThen(null));
        npe("LongUnaryOperator.compose(null)", () -> lu.compose(null));
        npe("DoublePredicate.or(null)", () -> dp.or(null));
        npe("Predicate.and(null)", () -> empty.and(null));
        npe("Predicate.not(null)", () -> Predicate.not(null));
        npe("Consumer.andThen(null)", () -> c.andThen(null));
        npe("BiFunction.andThen(null)", () -> add.andThen(null));
        npe("Function.andThen(null)", () -> show.andThen(null));
        npe("Function.compose(null)", () -> show.compose(null));
    }
}
