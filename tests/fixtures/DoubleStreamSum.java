import java.util.*;
import java.util.function.*;
import java.util.stream.*;

/**
 * DoubleStream.sum, average and DoubleSummaryStatistics against candidate summation schemes the
 * fixture computes itself, on inputs built to separate them: plain, Kahan, Kahan with a final
 * correction, Kahan falling back to the plain sum on NaN, Neumaier and pairwise. Then which merge
 * rule combine follows, and the statistics constructors' checks.
 */
public class DoubleStreamSum {
    static double naive(double[] a) { double s = 0; for (double x : a) s += x; return s; }

    static double kahan(double[] a) {
        double s = 0, c = 0;
        for (double x : a) { double y = x - c; double t = s + y; c = (t - s) - y; s = t; }
        return s;
    }

    static double kahanCorrected(double[] a) {
        double s = 0, c = 0;
        for (double x : a) { double y = x - c; double t = s + y; c = (t - s) - y; s = t; }
        return s - c;
    }

    static double kahanOrPlainIfNaN(double[] a) {
        double k = kahan(a);
        return Double.isNaN(k) ? naive(a) : k;
    }

    static double kahanOrPlainIfNaNAndInfinite(double[] a) {
        double k = kahan(a), p = naive(a);
        return Double.isNaN(k) && Double.isInfinite(p) ? p : k;
    }

    static double neumaier(double[] a) {
        double s = 0, c = 0;
        for (double x : a) {
            double t = s + x;
            c += Math.abs(s) >= Math.abs(x) ? (s - t) + x : (x - t) + s;
            s = t;
        }
        return s + c;
    }

    static double pairwise(double[] a, int lo, int hi) {
        if (hi - lo == 0) return 0;
        if (hi - lo == 1) return a[lo];
        int mid = (lo + hi) >>> 1;
        return pairwise(a, lo, mid) + pairwise(a, mid, hi);
    }

    static final Map<String, ToDoubleFunction<double[]>> CANDIDATES = new LinkedHashMap<>();
    static {
        CANDIDATES.put("naive", DoubleStreamSum::naive);
        CANDIDATES.put("kahan", DoubleStreamSum::kahan);
        CANDIDATES.put("kahan-corrected", DoubleStreamSum::kahanCorrected);
        CANDIDATES.put("kahan|plain-if-NaN", DoubleStreamSum::kahanOrPlainIfNaN);
        CANDIDATES.put("kahan|plain-if-NaN-and-inf", DoubleStreamSum::kahanOrPlainIfNaNAndInfinite);
        CANDIDATES.put("neumaier", DoubleStreamSum::neumaier);
        CANDIDATES.put("pairwise", a -> pairwise(a, 0, a.length));
    }

    static String matches(double value, double[] a) {
        StringBuilder j = new StringBuilder();
        for (var e : CANDIDATES.entrySet()) {
            if (Double.compare(e.getValue().applyAsDouble(a), value) == 0) j.append(j.length() == 0 ? "" : ",").append(e.getKey());
        }
        return j.length() == 0 ? "none" : j.toString();
    }

    static void show(String name, double... a) {
        double sum = DoubleStream.of(a).sum();
        double stats = DoubleStream.of(a).summaryStatistics().getSum();
        OptionalDouble avg = DoubleStream.of(a).average();
        System.out.println(name + ": sum " + sum + " [" + matches(sum, a) + "] stats " + stats + " [" + matches(stats, a) + "] average "
                + (avg.isPresent() ? avg.getAsDouble() + " (sum/n " + (sum / a.length) + ")" : "empty"));
    }

    public static void main(String[] args) {
        show("empty");
        show("one", 0.1);
        show("big small minus big", 1e100, 1.0, -1e100);
        show("small big minus big", 1.0, 1e100, -1e100);
        show("big minus big small", 1e100, -1e100, 1.0);
        show("tenths x10", 0.1, 0.1, 0.1, 0.1, 0.1, 0.1, 0.1, 0.1, 0.1, 0.1);
        show("1 then 1e-16 x10", 1.0, 1e-16, 1e-16, 1e-16, 1e-16, 1e-16, 1e-16, 1e-16, 1e-16, 1e-16, 1e-16);
        show("negative zero", -0.0);
        show("negative zeros", -0.0, -0.0);
        show("zero and negative zero", 0.0, -0.0);
        show("NaN", 1.0, Double.NaN, 2.0);
        show("inf", Double.POSITIVE_INFINITY, 1.0);
        show("inf and -inf", Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
        show("-inf", 1.0, Double.NEGATIVE_INFINITY);
        show("two infs", Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY);
        show("overflow", Double.MAX_VALUE, Double.MAX_VALUE);
        show("overflow back", Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE);
        show("max plus ulp", Double.MAX_VALUE, Math.ulp(Double.MAX_VALUE) / 2);
        show("min values", Double.MIN_VALUE, Double.MIN_VALUE, -Double.MIN_VALUE);
        Random rnd = new Random(42);
        for (int round = 0; round < 12; round++) {
            double[] a = new double[1000 + round * 997];
            for (int i = 0; i < a.length; i++) a[i] = (rnd.nextDouble() - 0.5) * Math.pow(10, rnd.nextInt(30) - 15);
            show("random " + round + " n=" + a.length, a);
        }
        double[] triple = {1e100, 1.0, -1e100};
        System.out.println("Stream mapToDouble sum: " + Arrays.stream(new Double[] {1e100, 1.0, -1e100}).mapToDouble(d -> d).sum());
        System.out.println("DoubleSummaryStatistics accept: " + statsAccept(triple));
        System.out.println("combine: " + combine());
        combineRules();
        constructors();
    }

    static void combineRules() {
        Map<String, Integer> wins = new LinkedHashMap<>();
        RULES.keySet().forEach(k -> wins.put(k, 0));
        Random rnd = new Random(11);
        int trials = 100;
        for (int t = 0; t < trials; t++) {
            double[] v = new double[2 + rnd.nextInt(300)];
            for (int i = 0; i < v.length; i++) v[i] = (rnd.nextDouble() - 0.5) * Math.pow(10, rnd.nextInt(30) - 15);
            int split = 1 + rnd.nextInt(v.length - 1);
            DoubleSummaryStatistics a = new DoubleSummaryStatistics(), b = new DoubleSummaryStatistics();
            for (int i = 0; i < split; i++) a.accept(v[i]);
            for (int i = split; i < v.length; i++) b.accept(v[i]);
            a.combine(b);
            double jvm = a.getSum();
            for (var e : RULES.entrySet()) {
                K x = of(v, 0, split), y = of(v, split, v.length);
                e.getValue().accept(x, y);
                if (Double.compare(x.result(), jvm) == 0) wins.merge(e.getKey(), 1, Integer::sum);
            }
        }
        System.out.println("trials " + trials + ": " + wins);
        DoubleSummaryStatistics a = new DoubleSummaryStatistics(), b = new DoubleSummaryStatistics();
        a.accept(Double.POSITIVE_INFINITY);
        b.accept(1);
        a.combine(b);
        System.out.println("inf combine " + a.getSum());
    }

    static void constructors() {
        t("negative count", () -> new DoubleSummaryStatistics(-1, 0, 0, 0));
        t("min > max", () -> new DoubleSummaryStatistics(1, 2, 1, 0));
        t("one NaN", () -> System.out.print(new DoubleSummaryStatistics(1, Double.NaN, 1, 0)));
        t("all NaN", () -> System.out.print(new DoubleSummaryStatistics(1, Double.NaN, Double.NaN, Double.NaN) + " "));
        t("count 0 junk", () -> System.out.print(new DoubleSummaryStatistics(0, 5, 1, 7) + " "));
        t("long negative count", () -> new LongSummaryStatistics(-1, 0, 0, 0));
        t("long min > max", () -> new LongSummaryStatistics(1, 2, 1, 0));
        t("long count 0 junk", () -> System.out.print(new LongSummaryStatistics(0, 5, 1, 7) + " "));
        t("int min > max", () -> new IntSummaryStatistics(1, 2, 1, 0));
        DoubleSummaryStatistics s = new DoubleSummaryStatistics(2, 1, 3, 1e100);
        s.accept(1.0);
        s.accept(-1e100);
        System.out.println("ctor then accept " + s.getSum());
    }

    /** Running Kahan state: s is the sum, c the overshoot of the last addition, p the plain sum. */
    static final class K {
        double s, c, p;
        void add(double x) { double y = x - c; double t = s + y; c = (t - s) - y; s = t; }
        void accept(double x) { add(x); p += x; }
        double result() { return Double.isNaN(s) ? p : s; }
    }

    static K of(double[] v, int lo, int hi) { K k = new K(); for (int i = lo; i < hi; i++) k.accept(v[i]); return k; }

    static final Map<String, BiConsumer<K, K>> RULES = new LinkedHashMap<>();
    static {
        RULES.put("plain", (a, b) -> { a.s += b.s; a.p += b.p; });
        RULES.put("sum only", (a, b) -> { a.add(b.s); a.p += b.p; });
        RULES.put("sum then -c", (a, b) -> { a.add(b.s); a.add(-b.c); a.p += b.p; });
        RULES.put("sum then +c", (a, b) -> { a.add(b.s); a.add(b.c); a.p += b.p; });
        RULES.put("-c then sum", (a, b) -> { a.add(-b.c); a.add(b.s); a.p += b.p; });
        RULES.put("+c then sum", (a, b) -> { a.add(b.c); a.add(b.s); a.p += b.p; });
    }

    static void t(String name, Runnable r) {
        try { r.run(); System.out.println(name + ": ok"); } catch (RuntimeException e) { System.out.println(name + ": " + e); }
    }

    static double statsAccept(double[] a) {
        DoubleSummaryStatistics s = new DoubleSummaryStatistics();
        for (double x : a) s.accept(x);
        return s.getSum();
    }

    static String combine() {
        DoubleSummaryStatistics a = new DoubleSummaryStatistics();
        a.accept(1e100);
        a.accept(1.0);
        DoubleSummaryStatistics b = new DoubleSummaryStatistics();
        b.accept(-1e100);
        a.combine(b);
        return a.getSum() + " " + a.getAverage();
    }
}
