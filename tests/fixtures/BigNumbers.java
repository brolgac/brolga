import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * BigInteger and BigDecimal over values from a seeded generator. Each operation's results are
 * folded into a checksum; the first few are printed in full so a mismatch names its inputs.
 */
public class BigNumbers {
    /** xorshift64*, so the inputs do not depend on java.util.Random. */
    static long state = 0x9E3779B97F4A7C15L;

    static long next() {
        state ^= state >>> 12;
        state ^= state << 25;
        state ^= state >>> 27;
        return state * 0x2545F4914F6CDD1DL;
    }

    static int below(int n) {
        return (int) ((next() >>> 33) % n);
    }

    /** A BigInteger with a random sign and a magnitude of 0 to `maxDigits` hex digits. */
    static BigInteger bigInteger(int maxDigits) {
        int digits = below(maxDigits + 1);
        StringBuilder sb = new StringBuilder();
        if (below(2) == 0) {
            sb.append('-');
        }
        sb.append("0");
        for (int i = 0; i < digits; i++) {
            sb.append(Character.forDigit(below(16), 16));
        }
        return new BigInteger(sb.toString(), 16);
    }

    static BigInteger interesting(int i) {
        return switch (i % 9) {
            case 0 -> BigInteger.ZERO;
            case 1 -> BigInteger.ONE;
            case 2 -> BigInteger.valueOf(Long.MAX_VALUE);
            case 3 -> BigInteger.valueOf(Long.MIN_VALUE);
            case 4 -> BigInteger.ONE.shiftLeft(64 + below(200)).subtract(BigInteger.ONE);
            case 5 -> BigInteger.ONE.shiftLeft(below(300)).negate();
            default -> bigInteger(i % 9 == 6 ? 6 : 120);
        };
    }

    static BigDecimal bigDecimal() {
        BigInteger unscaled = below(5) == 0 ? interesting(below(9)) : bigInteger(below(3) == 0 ? 60 : 12);
        int scale = below(40) - 15;
        return new BigDecimal(unscaled, scale);
    }

    static final Map<String, long[]> sums = new LinkedHashMap<>();
    static final Map<String, Integer> shown = new LinkedHashMap<>();

    static void record(String op, String inputs, Supplier<Object> result) {
        String text;
        try {
            Object value = result.get();
            text = value instanceof byte[] b ? Arrays.toString(b)
                    : value instanceof Object[] a ? Arrays.toString(a) : String.valueOf(value);
        } catch (ArithmeticException | NumberFormatException e) {
            text = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        long[] sum = sums.computeIfAbsent(op, k -> new long[2]);
        sum[0] = sum[0] * 31 + text.hashCode();
        sum[1]++;
        int count = shown.merge(op, 1, Integer::sum);
        if (count <= 3) {
            System.out.println(op + "(" + inputs + ") = " + text);
        }
    }

    static final RoundingMode[] MODES = RoundingMode.values();

    public static void main(String[] args) {
        integers();
        large();
        decimals();
        conversions();
        failures();
        edges();
        notOfPowersOfTwo();
        for (Map.Entry<String, long[]> e : sums.entrySet()) {
            System.out.println("checksum " + e.getKey() + " x" + e.getValue()[1] + " = "
                    + Long.toHexString(e.getValue()[0]));
        }
    }

    /**
     * not() of a negative power of two carries out of its top word. The result must equal, compare
     * with and hash like the same number made another way.
     */
    static void notOfPowersOfTwo() {
        for (int bits : new int[] {0, 1, 31, 32, 33, 63, 64, 65, 95, 96, 128, 200}) {
            BigInteger x = BigInteger.ONE.shiftLeft(bits).negate();
            BigInteger n = x.not();
            BigInteger same = x.negate().subtract(BigInteger.ONE);
            System.out.println("not -2^" + bits + " " + n + " eq " + n.equals(same) + " " + same.equals(n) + " cmp "
                    + n.compareTo(same) + " " + same.compareTo(n) + " hash " + (n.hashCode() == same.hashCode()) + " bits "
                    + n.bitLength() + " " + n.bitCount() + " sign " + n.signum() + " bytes "
                    + Arrays.toString(n.toByteArray()) + " " + n.equals(n.add(BigInteger.ZERO)));
        }
    }

    /** Equality against inflated values, zero to a power, and the MathContext and RoundingMode parsers. */
    static void edges() {
        BigDecimal inflated = new BigDecimal("-2640685681750310480958248833722239544954808005510453153446E-18");
        BigDecimal[] zeros = {new BigDecimal("0E-18"), BigDecimal.ZERO, new BigDecimal("0E20")};
        for (BigDecimal zero : zeros) {
            BigDecimal same = inflated.setScale(zero.scale(), RoundingMode.DOWN);
            System.out.println("equals " + zero + " " + zero.equals(same) + " " + same.equals(zero) + " "
                    + zero.compareTo(same) + " " + zero.equals(zero.abs()));
        }
        BigDecimal big = new BigDecimal(BigInteger.ONE.shiftLeft(70), 3);
        System.out.println("equals inflated " + big.equals(new BigDecimal(BigInteger.ONE.shiftLeft(70), 3)) + " "
                + big.equals(new BigDecimal(BigInteger.ONE.shiftLeft(70).add(BigInteger.ONE), 3)));
        String[] bases = {"0", "0E-5", "2", "-1"};
        int[] exponents = {0, 1, 9, 10, 18, -1, -9, -10, 999999999, 1000000000};
        MathContext[] contexts = {new MathContext(1), new MathContext(2, RoundingMode.FLOOR), MathContext.UNLIMITED};
        for (String base : bases) {
            for (int n : exponents) {
                StringBuilder line = new StringBuilder("pow " + base + "^" + n + ":");
                for (MathContext mc : contexts) {
                    if (mc.getPrecision() == 0 && n == 999999999 && !base.startsWith("0")) {
                        line.append(" (skipped)");
                        continue;
                    }
                    try {
                        line.append(' ').append(new BigDecimal(base).pow(n, mc));
                    } catch (ArithmeticException e) {
                        line.append(' ').append(e.getMessage());
                    }
                }
                System.out.println(line);
            }
        }
        String[] texts = {"precision=5 roundingMode=BOGUS", "precision=-1 roundingMode=HALF_UP", null,
            "precision=5 roundingMode=HALF_UP", "precision=5  roundingMode=HALF_UP", "precision=x roundingMode=UP",
            "precision=99999999999 roundingMode=UP", "precision=2147483647 roundingMode=UP",
            "precision= roundingMode=UP", "precision=5 roundingMode=", "precision=5 roundingmode=UP", "",
            "precision=5", "precision=5 roundingMode=UP ", " precision=5 roundingMode=UP",
            "precision=+5 roundingMode=UP", "precision=05 roundingMode=UP", "precision=-0 roundingMode=UP",
            "precision=5 roundingMode=up", "precision=5roundingMode=UP", "precision=-1 roundingMode=BOGUS",
            "precision=1 roundingMode=UP roundingMode=UP", "precision=0x10 roundingMode=UP"};
        for (String text : texts) {
            try {
                System.out.println("MathContext(" + text + ") = " + new MathContext(text));
            } catch (RuntimeException e) {
                System.out.println("MathContext(" + text + ") = " + e.getClass().getName() + ": " + e.getMessage());
            }
        }
        for (int mode : new int[] {-1, 0, 7, 8, Integer.MIN_VALUE}) {
            try {
                System.out.println("RoundingMode.valueOf(" + mode + ") = " + RoundingMode.valueOf(mode));
            } catch (IllegalArgumentException e) {
                System.out.println("RoundingMode.valueOf(" + mode + ") = " + e.getMessage());
            }
        }
    }

    /** A BigInteger with a random sign whose magnitude is exactly `words` 32-bit words long. */
    static BigInteger exactWords(int words) {
        StringBuilder sb = new StringBuilder(below(2) == 0 ? "-" : "");
        sb.append(Character.forDigit(1 + below(15), 16));
        for (int i = 1; i < words * 8; i++) {
            sb.append(Character.forDigit(below(16), 16));
        }
        return new BigInteger(sb.toString(), 16);
    }

    /** A short stand-in for a large result: bit length, hash of the decimal text, low 64 bits. */
    static String digest(BigInteger v) {
        return v.signum() + ":" + v.bitLength() + ":" + Integer.toHexString(v.toString().hashCode()) + ":"
                + Long.toHexString(v.longValue());
    }

    /** Operands on both sides of the 63-word Karatsuba threshold, and far above it. */
    static void large() {
        int[] sizes = {40, 62, 63, 64, 70, 130, 300};
        for (int x : sizes) {
            for (int y : sizes) {
                BigInteger a = exactWords(x);
                BigInteger b = exactWords(y);
                BigInteger c = exactWords(Math.max(1, Math.min(x, y) / 2));
                String in = x + " words, " + y + " words";
                BigInteger product = a.multiply(b);
                record("large multiply", in, () -> digest(product));
                record("large parallelMultiply", in, () -> digest(a.parallelMultiply(b)));
                record("large divide back", in, () -> product.add(c).divide(b).equals(a) + " "
                        + digest(product.add(c).remainder(b)));
                record("large divideAndRemainder", in, () -> {
                    BigInteger[] qr = a.divideAndRemainder(b);
                    return digest(qr[0]) + " " + digest(qr[1]);
                });
                record("large gcd", in, () -> digest(product.gcd(a.multiply(c))));
                record("large mod", in, () -> digest(product.mod(c.abs().add(BigInteger.ONE))));
            }
            BigInteger a = exactWords(x);
            String in = x + " words";
            record("large square", in, () -> digest(a.multiply(a)));
            record("large pow", in, () -> digest(a.pow(3)));
            record("large sqrt", in, () -> {
                BigInteger[] sr = a.abs().sqrtAndRemainder();
                return digest(sr[0]) + " " + digest(sr[1]);
            });
            record("large toString", in, () -> Integer.toHexString(a.toString(7).hashCode()) + " "
                    + new BigInteger(a.toString(36), 36).equals(a));
            record("large shifts", in, () -> digest(a.shiftLeft(1000).shiftRight(997)) + " " + digest(a.not().xor(a.shiftRight(33))));
        }
    }

    static void integers() {
        for (int i = 0; i < 400; i++) {
            BigInteger a = interesting(i);
            BigInteger b = interesting(i * 7 + 3);
            String in = a + ", " + b;
            record("add", in, () -> a.add(b));
            record("subtract", in, () -> a.subtract(b));
            record("multiply", in, () -> a.multiply(b));
            record("parallelMultiply", in, () -> a.parallelMultiply(b));
            record("divide", in, () -> a.divide(b));
            record("remainder", in, () -> a.remainder(b));
            record("divideAndRemainder", in, () -> a.divideAndRemainder(b));
            record("mod", in, () -> a.mod(b));
            record("gcd", in, () -> a.gcd(b));
            record("compareTo", in, () -> a.compareTo(b));
            record("equals", in, () -> a.equals(b));
            record("min/max", in, () -> a.min(b) + "/" + a.max(b));
            record("and", in, () -> a.and(b));
            record("or", in, () -> a.or(b));
            record("xor", in, () -> a.xor(b));
            record("andNot", in, () -> a.andNot(b));
            record("not", in, () -> a.not());
            record("negate/abs/signum", in, () -> a.negate() + "/" + a.abs() + "/" + a.signum());
            int shift = below(300) - 100;
            record("shiftLeft", a + ", " + shift, () -> a.shiftLeft(shift));
            record("shiftRight", a + ", " + shift, () -> a.shiftRight(shift));
            int bit = below(260);
            record("bits", a + ", " + bit, () -> a.testBit(bit) + " " + a.setBit(bit) + " " + a.clearBit(bit) + " "
                    + a.flipBit(bit));
            record("bitCount/bitLength/lowest", in, () -> a.bitCount() + " " + a.bitLength() + " " + a.getLowestSetBit());
            int exponent = below(40);
            record("pow", a + ", " + exponent, () -> a.pow(exponent));
            BigInteger m = b.abs().add(BigInteger.ONE);
            record("modPow", a + ", " + exponent + ", " + m, () -> a.modPow(BigInteger.valueOf(exponent), m));
            record("modPow negative exponent", a + ", " + m, () -> a.modPow(BigInteger.valueOf(-3), m));
            record("modInverse", a + ", " + m, () -> a.modInverse(m));
            record("sqrt", in, () -> a.abs().sqrt());
            record("sqrtAndRemainder", in, () -> a.abs().sqrtAndRemainder());
            int radix = 2 + below(35);
            record("toString(radix)", a + ", " + radix, () -> a.toString(radix));
            record("parse(radix)", a + ", " + radix, () -> new BigInteger(a.toString(radix), radix));
            record("toByteArray", in, () -> a.toByteArray());
            record("fromBytes", in, () -> new BigInteger(a.toByteArray()));
            byte[] bytes = a.toByteArray();
            record("fromBytesRange", in, () -> bytes.length < 2 ? "short" : new BigInteger(bytes, 1, bytes.length - 1));
            record("fromMagnitude", in, () -> new BigInteger(b.signum() == 0 ? 0 : 1, a.abs().toByteArray()));
            record("fromMagnitudeRange", in, () -> new BigInteger(-1, bytes, 0, bytes.length));
            record("hashCode", in, () -> a.hashCode());
            record("longValue/intValue", in, () -> a.longValue() + " " + a.intValue() + " " + a.shortValue() + " "
                    + a.byteValue());
            record("doubleValue", in, () -> a.doubleValue());
            record("floatValue", in, () -> a.floatValue());
            record("exact", in, () -> {
                try {
                    return a.longValueExact() + " " + a.intValueExact();
                } catch (ArithmeticException e) {
                    return e.getMessage();
                }
            });
            BigInteger small = a.abs().mod(BigInteger.valueOf(100000)).add(BigInteger.TWO);
            record("isProbablePrime", small.toString(), () -> small.isProbablePrime(50));
            record("nextProbablePrime", small.toString(), () -> small.nextProbablePrime());
        }
    }

    static void decimals() {
        for (int i = 0; i < 400; i++) {
            BigDecimal a = bigDecimal();
            BigDecimal b = bigDecimal();
            MathContext mc = new MathContext(1 + below(30), MODES[below(MODES.length - 1)]);
            RoundingMode mode = MODES[below(MODES.length)];
            String in = a + ", " + b;
            String inMc = in + ", " + mc;
            record("dadd", in, () -> a.add(b));
            record("dadd mc", inMc, () -> a.add(b, mc));
            record("dsubtract mc", inMc, () -> a.subtract(b, mc));
            record("dmultiply", in, () -> a.multiply(b));
            record("dmultiply mc", inMc, () -> a.multiply(b, mc));
            record("ddivide", in, () -> a.divide(b));
            record("ddivide mc", inMc, () -> a.divide(b, mc));
            int scale = below(30) - 10;
            record("ddivide scale", in + ", " + scale + ", " + mode, () -> a.divide(b, scale, mode));
            record("ddivide mode", in + ", " + mode, () -> a.divide(b, mode));
            record("divideToIntegralValue", in, () -> a.divideToIntegralValue(b));
            record("divideToIntegralValue mc", inMc, () -> a.divideToIntegralValue(b, mc));
            record("dremainder", in, () -> a.remainder(b));
            record("ddivideAndRemainder mc", inMc, () -> a.divideAndRemainder(b, mc));
            record("dcompareTo/equals", in, () -> a.compareTo(b) + " " + a.equals(b) + " " + a.min(b) + " " + a.max(b));
            record("dhashCode", in, () -> a.hashCode());
            record("setScale", a + ", " + scale + ", " + mode, () -> a.setScale(scale, mode));
            record("round", a + ", " + mc, () -> a.round(mc));
            record("plus mc/negate mc/abs mc", a + ", " + mc, () -> a.plus(mc) + " " + a.negate(mc) + " " + a.abs(mc));
            record("stripTrailingZeros", a.toString(), () -> a.stripTrailingZeros());
            record("toString", a.unscaledValue() + "e" + a.scale(), () -> a.toString());
            record("toEngineeringString", a.toString(), () -> a.toEngineeringString());
            record("toPlainString", a.toString(), () -> a.toPlainString());
            record("precision/scale/signum", a.toString(), () -> a.precision() + " " + a.scale() + " " + a.signum());
            record("ulp", a.toString(), () -> a.ulp());
            int move = below(40) - 20;
            record("movePoint", a + ", " + move, () -> a.movePointLeft(move) + " " + a.movePointRight(move));
            record("scaleByPowerOfTen", a + ", " + move, () -> a.scaleByPowerOfTen(move));
            int exponent = below(12);
            record("dpow", a + ", " + exponent, () -> a.pow(exponent));
            int signedExponent = below(20) - 10;
            record("dpow mc", a + ", " + signedExponent + ", " + mc, () -> a.pow(signedExponent, mc));
            record("dsqrt", a + ", " + mc, () -> a.abs().sqrt(mc));
            BigDecimal square = a.multiply(a);
            record("dsqrt exact", square.toString(), () -> square.sqrt(MathContext.UNLIMITED));
            record("dsqrt exact rounded", square + ", " + mc, () -> square.sqrt(mc));
            record("doubleValue/floatValue", a.toString(), () -> a.doubleValue() + " " + a.floatValue());
            record("toBigInteger", a.toString(), () -> a.toBigInteger());
            record("toBigIntegerExact", a.toString(), () -> a.toBigIntegerExact());
            record("longValue/intValue", a.toString(), () -> a.longValue() + " " + a.intValue());
            record("longValueExact", a.toString(), () -> a.longValueExact());
            record("intValueExact", a.toString(), () -> a.intValueExact());
            record("parse", a.toString(), () -> new BigDecimal(a.toString()));
            record("parse engineering", a.toString(), () -> new BigDecimal(a.toEngineeringString()));
            record("parse mc", a + ", " + mc, () -> new BigDecimal(a.toString(), mc));
        }
    }

    static void conversions() {
        for (int i = 0; i < 300; i++) {
            double d = switch (i % 6) {
                case 0 -> Double.longBitsToDouble(next());
                case 1 -> (next() >> 11) / 1e6;
                case 2 -> below(1000) / 8.0;
                case 3 -> Math.scalb((double) (next() >>> 11), below(200) - 100);
                case 4 -> 0.1 * below(100);
                default -> (float) Double.longBitsToDouble(next());
            };
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                d = i;
            }
            double v = d;
            record("new BigDecimal(double)", Double.toString(v), () -> new BigDecimal(v));
            record("valueOf(double)", Double.toString(v), () -> BigDecimal.valueOf(v));
            MathContext mc = new MathContext(1 + below(20), MODES[below(MODES.length - 1)]);
            record("new BigDecimal(double, mc)", v + ", " + mc, () -> new BigDecimal(v, mc));
            record("round trip", Double.toString(v), () -> new BigDecimal(v).doubleValue() == v);
            long l = next() >> below(64);
            int scale = below(30) - 10;
            record("valueOf(long, scale)", l + ", " + scale, () -> BigDecimal.valueOf(l, scale));
            record("new BigDecimal(long, mc)", l + ", " + mc, () -> new BigDecimal(l, mc));
            record("new BigDecimal(int)", Integer.toString((int) l), () -> new BigDecimal((int) l));
            String digits = Long.toString(l);
            char[] chars = ("x" + digits + "e5y").toCharArray();
            record("new BigDecimal(char[], off, len)", digits, () -> new BigDecimal(chars, 1, digits.length() + 2));
        }
        String[] texts = {"0", "-0", "+1", "1e10", "1E+10", "1e-10", "-1.5e-3", ".5", "5.", "0.000", "1e2147483647",
                "123.456e-7", "00012.3400", "1_000", "", "-", "1e", "e5", "1.2.3", "0x10", " 1", "1 ", "١٢",
                "1e99999999999", "9.99999999999999999999e999"};
        for (String t : texts) {
            record("parse text", '"' + t + '"', () -> new BigDecimal(t));
            record("parse integer text", '"' + t + '"', () -> new BigInteger(t));
        }
        BigInteger[] samples = {BigInteger.ONE.shiftLeft(1023), BigInteger.ONE.shiftLeft(1024),
                BigInteger.ONE.shiftLeft(1024).subtract(BigInteger.ONE.shiftLeft(970)),
                BigInteger.ONE.shiftLeft(53).add(BigInteger.ONE), BigInteger.ONE.shiftLeft(54).add(BigInteger.valueOf(3)),
                BigInteger.ONE.shiftLeft(128).subtract(BigInteger.ONE.shiftLeft(103))};
        for (BigInteger s : samples) {
            record("edge doubleValue", s.toString(16), () -> s.doubleValue() + " " + s.floatValue() + " "
                    + s.negate().doubleValue());
        }
        record("constants", "", () -> BigDecimal.ZERO + " " + BigDecimal.ONE + " " + BigDecimal.TWO + " "
                + BigDecimal.TEN + " " + BigInteger.TWO + " " + BigInteger.TEN);
        record("MathContext", "", () -> MathContext.DECIMAL32 + " " + MathContext.DECIMAL64 + " "
                + MathContext.DECIMAL128 + " " + MathContext.UNLIMITED + " " + new MathContext("precision=5 roundingMode=FLOOR"));
        record("RoundingMode", "", () -> Arrays.toString(RoundingMode.values()) + " " + RoundingMode.valueOf(4)
                + " " + RoundingMode.valueOf("CEILING"));
    }

    static void failures() {
        BigInteger x = BigInteger.valueOf(12);
        BigDecimal d = new BigDecimal("1.5");
        Supplier<?>[] cases = {
            () -> x.divide(BigInteger.ZERO),
            () -> x.mod(BigInteger.valueOf(-3)),
            () -> x.modInverse(BigInteger.valueOf(8)),
            () -> x.pow(-1),
            () -> x.negate().sqrt(),
            () -> new BigInteger("12z"),
            () -> new BigInteger("1", 99),
            () -> new BigInteger(new byte[0]),
            () -> BigInteger.ONE.shiftLeft(Integer.MAX_VALUE),
            () -> BigInteger.ONE.shiftLeft(Integer.MIN_VALUE),
            () -> BigInteger.ONE.negate().shiftLeft(Integer.MIN_VALUE),
            () -> BigInteger.ONE.shiftRight(Integer.MIN_VALUE),
            () -> BigInteger.ONE.shiftRight(-Integer.MAX_VALUE),
            () -> BigInteger.ZERO.shiftRight(Integer.MIN_VALUE),
            () -> BigDecimal.ONE.setScale(Integer.MAX_VALUE),
            () -> BigDecimal.ONE.setScale(Integer.MAX_VALUE - 1),
            () -> BigDecimal.ONE.setScale(Integer.MIN_VALUE),
            () -> BigDecimal.ZERO.setScale(Integer.MAX_VALUE).scale(),
            () -> new BigDecimal(BigInteger.ZERO, Integer.MAX_VALUE).setScale(Integer.MIN_VALUE).scale(),
            () -> new BigDecimal("1e-5").setScale(Integer.MIN_VALUE + 5, RoundingMode.DOWN),
            () -> new BigDecimal("1e-5").setScale(Integer.MIN_VALUE + 6, RoundingMode.DOWN),
            () -> new BigDecimal("1e5").setScale(Integer.MAX_VALUE),
            () -> new BigDecimal(BigInteger.ONE, Integer.MIN_VALUE).setScale(0),
            () -> new BigDecimal(BigInteger.ONE, Integer.MIN_VALUE).setScale(Integer.MIN_VALUE + 1),
            () -> new BigInteger(2, new byte[] {1}),
            () -> d.divide(BigDecimal.ZERO),
            () -> BigDecimal.ONE.divide(BigDecimal.valueOf(3)),
            () -> d.setScale(0),
            () -> d.setScale(0, RoundingMode.UNNECESSARY),
            () -> d.intValueExact(),
            () -> new BigDecimal("1e20").longValueExact(),
            () -> d.toBigIntegerExact(),
            () -> d.negate().sqrt(MathContext.DECIMAL64),
            () -> BigDecimal.valueOf(2).sqrt(MathContext.UNLIMITED),
            () -> BigDecimal.valueOf(2).sqrt(new MathContext(5, RoundingMode.UNNECESSARY)),
            () -> new BigDecimal("1.5129").sqrt(new MathContext(2, RoundingMode.UNNECESSARY)),
            () -> new BigDecimal("1.5129").sqrt(new MathContext(3, RoundingMode.UNNECESSARY)),
            () -> new BigDecimal("100").sqrt(new MathContext(1)),
            () -> new BigDecimal("4.00").sqrt(MathContext.DECIMAL64),
            () -> new BigDecimal("0.000").sqrt(MathContext.DECIMAL64),
            () -> new BigDecimal("1E+7").sqrt(MathContext.DECIMAL64),
            () -> d.pow(-1),
            () -> d.pow(1000000000),
            () -> BigDecimal.ONE.pow(Integer.MIN_VALUE, new MathContext(10)),
            () -> BigDecimal.ONE.pow(Integer.MIN_VALUE + 1, new MathContext(10)),
            () -> BigDecimal.ONE.pow(-999999999, new MathContext(9)),
            () -> new BigDecimal(Double.NaN),
            () -> BigDecimal.valueOf(Double.POSITIVE_INFINITY),
            () -> new MathContext(-1),
            () -> new MathContext("precision=5"),
            () -> BigDecimal.ONE.scaleByPowerOfTen(Integer.MIN_VALUE),
            () -> new BigDecimal(BigInteger.ONE, Integer.MIN_VALUE).add(new BigDecimal(BigInteger.ONE, 1)),
        };
        for (int i = 0; i < cases.length; i++) {
            Supplier<?> c = cases[i];
            try {
                System.out.println("failure " + i + ": " + c.get());
            } catch (RuntimeException e) {
                System.out.println("failure " + i + ": " + e.getClass().getName() + ": " + e.getMessage());
            }
        }
    }
}
