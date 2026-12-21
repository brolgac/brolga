import java.math.*;
import java.util.function.Supplier;

/** BigDecimal operations within a few units of scale ±2^31, where the JVM's results and exceptions are the reference. */
public class BigDecimalNearScaleLimits {
    static void show(String label, Supplier<BigDecimal> s) {
        String out;
        try {
            BigDecimal r = s.get();
            String unscaled = r.unscaledValue().bitLength() < 200 ? r.unscaledValue().toString() : "bits=" + r.unscaledValue().bitLength();
            out = "scale=" + r.scale() + " unscaled=" + unscaled + " precision=" + r.precision();
        } catch (ArithmeticException e) {
            out = e.getClass().getSimpleName() + " " + e.getMessage();
        }
        System.out.println(label + ": " + out);
    }

    static BigDecimal at(String unscaled, long scale) {
        return new BigDecimal(new BigInteger(unscaled), (int) scale);
    }

    static final long MAX = Integer.MAX_VALUE;
    static final long MIN = Integer.MIN_VALUE;

    public static void main(String[] args) {
        BigDecimal tiny = at("1", MAX);
        BigDecimal huge = at("1", MIN);

        // add and subtract with a MathContext across the whole scale range
        for (int precision : new int[] {1, 3, 20}) {
            for (RoundingMode mode : RoundingMode.values()) {
                MathContext mc = new MathContext(precision, mode);
                String tag = " mc" + precision + " " + mode;
                for (String larger : new String[] {"1", "-1", "12345", "999", "5"}) {
                    BigDecimal a = new BigDecimal(larger);
                    show(larger + " + tiny" + tag, () -> a.add(tiny, mc));
                    show(larger + " - tiny" + tag, () -> a.subtract(tiny, mc));
                    show("tiny + " + larger + tag, () -> tiny.add(a, mc));
                    show("tiny - " + larger + tag, () -> tiny.subtract(a, mc));
                    show(larger + " + huge" + tag, () -> a.add(huge, mc));
                }
            }
        }
        show("1 + (1, MAX-1) mc3", () -> BigDecimal.ONE.add(at("1", MAX - 1), new MathContext(3)));
        show("12 + tiny mc50", () -> new BigDecimal(12).add(tiny, new MathContext(50)));
        show("1.5 + (7, MIN+2) mc2", () -> new BigDecimal("1.5").add(at("7", MIN + 2), new MathContext(2)));

        // divide to a given scale, with the dividend at either end of the scale range
        String[] divisors = {"1", "3", "7", "10", "0.5", "123456789012345678901234567890"};
        long[] minScales = {0, 2, -5, 1000000, MAX, 2147483645L, -2147483640L};
        for (int j : new int[] {0, 1, 2, 5}) {
            for (String d : divisors) {
                for (long scale : minScales) {
                    BigDecimal n = at("7", MIN + j);
                    show("(7, MIN+" + j + ") / " + d + " at " + scale, () -> n.divide(new BigDecimal(d), (int) scale, RoundingMode.HALF_UP));
                }
            }
        }
        long[] maxScales = {0, -2, 5, -1000000, MIN, -2147483645L, 2147483640L, -2147483647L};
        for (int j : new int[] {0, 1, 2, 5}) {
            for (String d : divisors) {
                for (long scale : maxScales) {
                    BigDecimal n = at("7", MAX - j);
                    show("(7, MAX-" + j + ") / " + d + " at " + scale, () -> n.divide(new BigDecimal(d), (int) scale, RoundingMode.HALF_UP));
                }
            }
        }
        for (long scale : new long[] {MIN, MIN + 1, MIN + 2, MIN + 100, 0, 2}) {
            show("huge / 3 at " + scale, () -> huge.divide(new BigDecimal(3), (int) scale, RoundingMode.HALF_UP));
        }

        // exact divide: the last scale below MAX that divides, for each pair
        String[] dividends = {"1", "5", "7", "12", "25", "100", "125", "1000", "12345", "123456789", "3"};
        String[] exactDivisors = {"1", "2", "4", "5", "8", "10", "16", "25", "125", "1000", "0.5", "0.25", "32", "20", "40", "0.01", "-3"};
        for (String u : dividends) {
            for (String d : exactDivisors) {
                BigDecimal divisor = new BigDecimal(d);
                long firstRefused = -1;
                for (long scale = MAX - 60; scale <= MAX; scale++) {
                    try {
                        at(u, scale).divide(divisor);
                    } catch (ArithmeticException e) {
                        firstRefused = scale;
                        break;
                    }
                }
                System.out.println(u + " / " + d + " first refused scale " + firstRefused);
            }
        }
        for (long scale : new long[] {MAX - 1, MAX, MIN, MIN + 1}) {
            show("(1, " + scale + ") / 10", () -> at("1", scale).divide(BigDecimal.TEN));
        }

        // divide with a MathContext
        for (long scale : new long[] {MAX, MAX - 1, MAX - 2, MAX - 20, 0, MIN, MIN + 1, MIN + 20}) {
            for (String d : new String[] {"1", "3", "10", "0.5", "2"}) {
                for (int precision : new int[] {1, 4, 30}) {
                    show("(1, " + scale + ") / " + d + " mc" + precision, () -> at("1", scale).divide(new BigDecimal(d), new MathContext(precision)));
                }
            }
        }
    }
}
