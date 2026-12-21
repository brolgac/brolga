import java.io.*;
import java.util.Random;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleUnaryOperator;

/**
 * Writes the raw result bits of Math's or StrictMath's methods to a file, so a JVM run and a
 * native run can be compared input by input with math_bits_compare.py.
 *
 * Usage: MathBits (math|strict|math-args) COUNT FILE. "strict" covers every StrictMath method
 * except random(); "math" covers Math's transcendental functions; "math-args" writes the
 * arguments "math" uses instead of its results, for math_ulps.py. Each method gets its special values
 * (every pair for two arguments, every triple of the first twelve for three), then COUNT seeded
 * inputs in four kinds: random bit patterns, uniform values over a main range, values spread
 * evenly over binary exponents, and values near breakpoints (multiples of pi/2, 1, overflow
 * limits; for integers, the type's limits and powers of two). Two-argument functions also get
 * pairs whose magnitudes differ by about 2^55 to 2^70.
 *
 * File layout, per method: its name (writeUTF), a type byte ('D' double, 'F' float, 'I' exact
 * integer), the result count (writeInt), then one long per result: raw double bits, raw float
 * bits, or the integer value. A thrown exception is written as EXCEPTION xor its class name's hash.
 * In "math-args" the type byte is 'A' and each input is two longs, the argument bits (the second
 * is 0 for one-argument functions).
 */
public class MathBits {
    static final long EXCEPTION = 0x5EED_0000_0000_0000L;

    static final double[] SPECIALS = {
        0.0, -0.0, Double.MIN_VALUE, -Double.MIN_VALUE, Double.MIN_NORMAL, -Double.MIN_NORMAL,
        Double.MAX_VALUE, -Double.MAX_VALUE, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
        Double.NaN, 1.0, -1.0, 0.5, -0.5, 2.0, -2.0, Math.E, Math.PI, -Math.PI, Math.PI / 2,
        -Math.PI / 2, Math.PI / 4, 0x1p-28, 0x1p-29, 0x1p-54, -0x1p-54, 22.0, -22.0, 709.78,
        710.475, -710.475, 745.2, 1e300, -1e300, 3 * Double.MIN_NORMAL, 0x1p1023, 1e22,
    };
    static final float[] FSPECIALS = {
        0f, -0f, Float.MIN_VALUE, -Float.MIN_VALUE, Float.MIN_NORMAL, -Float.MIN_NORMAL,
        Float.MAX_VALUE, -Float.MAX_VALUE, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
        Float.NaN, 1f, -1f, 0.5f, -0.5f, 2f, -2f, 1e30f, -1e30f, 0x1p-126f, 0x1p127f, 3.5f, -2.5f,
    };
    static final long[] LSPECIALS = {
        0, 1, -1, 2, -2, 3, 31, 32, 63, 64, Integer.MAX_VALUE, Integer.MIN_VALUE,
        Integer.MAX_VALUE - 1L, Integer.MIN_VALUE + 1L, 1L << 32, Long.MAX_VALUE, Long.MIN_VALUE,
        Long.MAX_VALUE - 1, Long.MIN_VALUE + 1, 1L << 62,
    };
    static final int[] ISPECIALS = {
        0, 1, -1, 2, -2, 3, 31, 32, 63, 64, Integer.MAX_VALUE, Integer.MIN_VALUE,
        Integer.MAX_VALUE - 1, Integer.MIN_VALUE + 1, 1 << 30, 1000, -1000, 1075, -1075, 2200, -2200,
    };

    static final double[] TRIG = {Math.PI / 2, Math.PI, 3 * Math.PI / 2, 2 * Math.PI, 1e5 * Math.PI, 0x1p20 * Math.PI, 0x1p60};
    static final double[] ONE = {1.0, 0.5, 2.0, Math.sqrt(2), Math.sqrt(0.5)};
    static final double[] ZERO = {0.0, 0.25, 0.5, 1.0, 22.0, 709.78, 710.47};

    interface D3 { double f(double x, double y, double z); }
    interface F1 { float f(float x); }
    interface F2 { float f(float x, float y); }
    interface F3 { float f(float x, float y, float z); }
    interface Inputs { long result(Random r, int i, boolean special); }

    static DataOutputStream out;
    static int count;
    static boolean argsMode;
    static long arg0, arg1;

    /** Writes one method's block; inputs below `specials` are special cases, the rest seeded. */
    static void emit(String name, char type, int specials, Inputs in) throws IOException {
        Random r = new Random(name.hashCode());
        out.writeUTF(name);
        out.writeByte(argsMode ? 'A' : type);
        out.writeInt(specials + count);
        for (int i = 0; i < specials + count; i++) {
            long v;
            try {
                v = in.result(r, i < specials ? i : i - specials, i < specials);
            } catch (RuntimeException e) {
                v = EXCEPTION ^ e.getClass().getName().hashCode();
            }
            if (argsMode) {
                out.writeLong(arg0);
                out.writeLong(arg1);
            } else {
                out.writeLong(v);
            }
        }
    }

    /** 2^e, built from bits so that inputs never depend on the pow being tested. */
    static double pow2(int e) {
        return Double.longBitsToDouble((1023L + e) << 52);
    }

    /** A double with a random sign and mantissa, and a binary exponent in [lo, hi]. */
    static double spread(Random r, int lo, int hi) {
        long sign = r.nextBoolean() ? Long.MIN_VALUE : 0;
        long exp = 1023L + lo + r.nextInt(hi - lo + 1);
        return Double.longBitsToDouble(sign | (exp << 52) | (r.nextLong() & 0xFFFFFFFFFFFFFL));
    }

    static double d(Random r, int i, double lo, double hi, double[] centres) {
        switch (i & 3) {
            case 0: return Double.longBitsToDouble(r.nextLong());
            case 1: return lo + (hi - lo) * r.nextDouble();
            case 2: return spread(r, -60, 12);
            default: {
                double c = centres[r.nextInt(centres.length)];
                double near = c + (2 * r.nextDouble() - 1) * pow2(-r.nextInt(60)) * Math.max(1, Math.abs(c));
                return r.nextBoolean() ? near : -near;
            }
        }
    }

    static double d(Random r, int i) {
        return d(r, i, -1e6, 1e6, ONE);
    }

    static float f(Random r, int i) {
        switch (i & 3) {
            case 0: return Float.intBitsToFloat(r.nextInt());
            case 1: return (float) (-1e6 + 2e6 * r.nextDouble());
            case 2: return (float) spread(r, -40, 12);
            default: return (float) d(r, 3);
        }
    }

    static long l(Random r, int i) {
        switch (i & 3) {
            case 0: return r.nextLong();
            case 1: return r.nextInt(2001) - 1000;
            case 2: return (r.nextBoolean() ? Long.MAX_VALUE : Long.MIN_VALUE) + r.nextInt(201) - 100;
            default: return (1L << r.nextInt(63)) + r.nextInt(3) - 1;
        }
    }

    static int n(Random r, int i) {
        switch (i & 3) {
            case 0: return r.nextInt();
            case 1: return r.nextInt(2001) - 1000;
            case 2: return (r.nextBoolean() ? Integer.MAX_VALUE : Integer.MIN_VALUE) + r.nextInt(201) - 100;
            default: return (1 << r.nextInt(31)) + r.nextInt(3) - 1;
        }
    }

    static long bits(double v) { return Double.doubleToRawLongBits(v); }
    static long bits(float v) { return Float.floatToRawIntBits(v); }

    static void d1(String name, double lo, double hi, double[] centres, DoubleUnaryOperator op) throws IOException {
        emit(name, 'D', SPECIALS.length, (r, i, s) -> {
            double x = s ? SPECIALS[i] : d(r, i, lo, hi, centres);
            arg0 = bits(x);
            arg1 = 0;
            return bits(op.applyAsDouble(x));
        });
    }

    static void d2(String name, double lo, double hi, DoubleBinaryOperator op) throws IOException {
        int k = SPECIALS.length;
        emit(name, 'D', k * k, (r, i, s) -> {
            double x, y;
            if (s) {
                x = SPECIALS[i / k];
                y = SPECIALS[i % k];
            } else switch (i & 3) {
                case 0: x = Double.longBitsToDouble(r.nextLong()); y = Double.longBitsToDouble(r.nextLong()); break;
                case 1: x = lo + (hi - lo) * r.nextDouble(); y = lo + (hi - lo) * r.nextDouble(); break;
                case 2: x = spread(r, -80, 80); y = spread(r, -80, 80); break;
                default:
                    x = spread(r, -20, 20);
                    y = x * pow2(55 + r.nextInt(16)) * (1 + r.nextDouble());
                    if (r.nextBoolean()) y = -y;
                    if (r.nextBoolean()) { double t = x; x = y; y = t; }
            }
            arg0 = bits(x);
            arg1 = bits(y);
            return bits(op.applyAsDouble(x, y));
        });
    }

    static void d3(String name, D3 op) throws IOException {
        emit(name, 'D', 12 * 12 * 12, (r, i, s) -> {
            if (s) return bits(op.f(SPECIALS[i / 144], SPECIALS[i / 12 % 12], SPECIALS[i % 12]));
            double x = d(r, i), y = d(r, i), z = (i & 3) == 3 ? -(x * y) * (1 + (2 * r.nextDouble() - 1) * pow2(-40)) : d(r, i);
            return bits(op.f(x, y, z));
        });
    }

    static void f1(String name, F1 op) throws IOException {
        emit(name, 'F', FSPECIALS.length, (r, i, s) -> bits(op.f(s ? FSPECIALS[i] : f(r, i))));
    }

    static void f2(String name, F2 op) throws IOException {
        int k = FSPECIALS.length;
        emit(name, 'F', k * k, (r, i, s) -> s ? bits(op.f(FSPECIALS[i / k], FSPECIALS[i % k])) : bits(op.f(f(r, i), f(r, i))));
    }

    static void f3(String name, F3 op) throws IOException {
        emit(name, 'F', 12 * 12 * 12, (r, i, s) -> {
            if (s) return bits(op.f(FSPECIALS[i / 144], FSPECIALS[i / 12 % 12], FSPECIALS[i % 12]));
            float x = f(r, i), y = f(r, i), z = (i & 3) == 3 ? -(x * y) : f(r, i);
            return bits(op.f(x, y, z));
        });
    }

    static void strict() throws IOException {
        d1("sin", -1e4, 1e4, TRIG, StrictMath::sin);
        d1("cos", -1e4, 1e4, TRIG, StrictMath::cos);
        d1("tan", -1e4, 1e4, TRIG, StrictMath::tan);
        d1("asin", -1, 1, ZERO, StrictMath::asin);
        d1("acos", -1, 1, ZERO, StrictMath::acos);
        d1("atan", -1e4, 1e4, ONE, StrictMath::atan);
        d1("exp", -745, 710, ZERO, StrictMath::exp);
        d1("expm1", -40, 710, ZERO, StrictMath::expm1);
        d1("log", 0, 1e6, ONE, StrictMath::log);
        d1("log10", 0, 1e6, ONE, StrictMath::log10);
        d1("log1p", -1, 1e6, ZERO, StrictMath::log1p);
        d1("sinh", -711, 711, ZERO, StrictMath::sinh);
        d1("cosh", -711, 711, ZERO, StrictMath::cosh);
        d1("tanh", -30, 30, ZERO, StrictMath::tanh);
        d1("cbrt", -1e6, 1e6, ONE, StrictMath::cbrt);
        d1("sqrt", 0, 1e6, ONE, StrictMath::sqrt);
        d1("toDegrees", -1e4, 1e4, TRIG, StrictMath::toDegrees);
        d1("toRadians", -1e6, 1e6, ZERO, StrictMath::toRadians);
        d1("rint", -1e6, 1e6, ONE, StrictMath::rint);
        d1("ceil", -1e6, 1e6, ONE, StrictMath::ceil);
        d1("floor", -1e6, 1e6, ONE, StrictMath::floor);
        d1("ulp", -1e6, 1e6, ONE, StrictMath::ulp);
        d1("signum", -1, 1, ZERO, StrictMath::signum);
        d1("nextUp", -1, 1, ZERO, StrictMath::nextUp);
        d1("nextDown", -1, 1, ZERO, StrictMath::nextDown);
        d1("abs", -1e6, 1e6, ONE, StrictMath::abs);
        d2("atan2", -1e4, 1e4, StrictMath::atan2);
        d2("hypot", -1e6, 1e6, StrictMath::hypot);
        d2("pow", 0, 100, StrictMath::pow);
        d2("IEEEremainder", -1e6, 1e6, StrictMath::IEEEremainder);
        d2("nextAfter", -1, 1, StrictMath::nextAfter);
        d2("copySign", -1e6, 1e6, StrictMath::copySign);
        d2("max", -1e6, 1e6, StrictMath::max);
        d2("min", -1e6, 1e6, StrictMath::min);
        d3("fma", StrictMath::fma);
        d3("clamp(double)", StrictMath::clamp);
        emit("getExponent(double)", 'I', SPECIALS.length, (r, i, s) -> StrictMath.getExponent(s ? SPECIALS[i] : d(r, i)));
        emit("round(double)", 'I', SPECIALS.length, (r, i, s) -> StrictMath.round(s ? SPECIALS[i] : d(r, i)));
        emit("scalb(double)", 'D', SPECIALS.length * ISPECIALS.length, (r, i, s) -> s
                ? bits(StrictMath.scalb(SPECIALS[i / ISPECIALS.length], ISPECIALS[i % ISPECIALS.length]))
                : bits(StrictMath.scalb(d(r, i), r.nextInt(4401) - 2200)));

        f1("abs(float)", StrictMath::abs);
        f1("ulp(float)", StrictMath::ulp);
        f1("signum(float)", StrictMath::signum);
        f1("nextUp(float)", StrictMath::nextUp);
        f1("nextDown(float)", StrictMath::nextDown);
        f2("copySign(float)", StrictMath::copySign);
        f2("max(float)", StrictMath::max);
        f2("min(float)", StrictMath::min);
        f3("fma(float)", StrictMath::fma);
        f3("clamp(float)", StrictMath::clamp);
        emit("getExponent(float)", 'I', FSPECIALS.length, (r, i, s) -> StrictMath.getExponent(s ? FSPECIALS[i] : f(r, i)));
        emit("round(float)", 'I', FSPECIALS.length, (r, i, s) -> StrictMath.round(s ? FSPECIALS[i] : f(r, i)));
        emit("nextAfter(float)", 'F', FSPECIALS.length * SPECIALS.length, (r, i, s) -> s
                ? bits(StrictMath.nextAfter(FSPECIALS[i / SPECIALS.length], SPECIALS[i % SPECIALS.length]))
                : bits(StrictMath.nextAfter(f(r, i), d(r, i))));
        emit("scalb(float)", 'F', FSPECIALS.length * ISPECIALS.length, (r, i, s) -> s
                ? bits(StrictMath.scalb(FSPECIALS[i / ISPECIALS.length], ISPECIALS[i % ISPECIALS.length]))
                : bits(StrictMath.scalb(f(r, i), r.nextInt(601) - 300)));

        integers();
    }

    interface I1 { long f(int x); }
    interface I2 { long f(int x, int y); }
    interface L1 { long f(long x); }
    interface L2 { long f(long x, long y); }
    interface LI { long f(long x, int y); }

    static void i1(String name, I1 op) throws IOException {
        emit(name, 'I', ISPECIALS.length, (r, i, s) -> op.f(s ? ISPECIALS[i] : n(r, i)));
    }

    static void i2(String name, I2 op) throws IOException {
        int k = ISPECIALS.length;
        emit(name, 'I', k * k, (r, i, s) -> s ? op.f(ISPECIALS[i / k], ISPECIALS[i % k]) : op.f(n(r, i), n(r, i)));
    }

    static void l1(String name, L1 op) throws IOException {
        emit(name, 'I', LSPECIALS.length, (r, i, s) -> op.f(s ? LSPECIALS[i] : l(r, i)));
    }

    static void l2(String name, L2 op) throws IOException {
        int k = LSPECIALS.length;
        emit(name, 'I', k * k, (r, i, s) -> s ? op.f(LSPECIALS[i / k], LSPECIALS[i % k]) : op.f(l(r, i), l(r, i)));
    }

    static void li(String name, LI op) throws IOException {
        int k = ISPECIALS.length;
        emit(name, 'I', LSPECIALS.length * k, (r, i, s) -> s ? op.f(LSPECIALS[i / k], ISPECIALS[i % k]) : op.f(l(r, i), n(r, i)));
    }

    /** A small exponent for the pow methods, so a base of 0, 1 or -1 does not loop for long. */
    static int e(Random r, int i) {
        return (i & 1) == 0 ? r.nextInt(70) - 4 : n(r, i);
    }

    static void integers() throws IOException {
        i1("abs(int)", StrictMath::abs);
        i1("absExact(int)", StrictMath::absExact);
        i1("negateExact(int)", StrictMath::negateExact);
        i1("incrementExact(int)", StrictMath::incrementExact);
        i1("decrementExact(int)", StrictMath::decrementExact);
        i2("max(int)", StrictMath::max);
        i2("min(int)", StrictMath::min);
        i2("addExact(int)", StrictMath::addExact);
        i2("subtractExact(int)", StrictMath::subtractExact);
        i2("multiplyExact(int)", StrictMath::multiplyExact);
        i2("multiplyFull", StrictMath::multiplyFull);
        i2("divideExact(int)", StrictMath::divideExact);
        i2("floorDiv(int)", StrictMath::floorDiv);
        i2("floorDivExact(int)", StrictMath::floorDivExact);
        i2("floorMod(int)", StrictMath::floorMod);
        i2("ceilDiv(int)", StrictMath::ceilDiv);
        i2("ceilDivExact(int)", StrictMath::ceilDivExact);
        i2("ceilMod(int)", StrictMath::ceilMod);
        i2("unsignedMultiplyExact(int)", StrictMath::unsignedMultiplyExact);
        emit("powExact(int)", 'I', ISPECIALS.length, (r, i, s) -> s ? StrictMath.powExact(ISPECIALS[i], 3) : StrictMath.powExact(n(r, i), e(r, i)));
        emit("unsignedPowExact(int)", 'I', ISPECIALS.length, (r, i, s) -> s ? StrictMath.unsignedPowExact(ISPECIALS[i], 3) : StrictMath.unsignedPowExact(n(r, i), e(r, i)));
        l1("abs(long)", StrictMath::abs);
        l1("absExact(long)", StrictMath::absExact);
        l1("negateExact(long)", StrictMath::negateExact);
        l1("incrementExact(long)", StrictMath::incrementExact);
        l1("decrementExact(long)", StrictMath::decrementExact);
        l1("toIntExact", StrictMath::toIntExact);
        l2("max(long)", StrictMath::max);
        l2("min(long)", StrictMath::min);
        l2("addExact(long)", StrictMath::addExact);
        l2("subtractExact(long)", StrictMath::subtractExact);
        l2("multiplyExact(long)", StrictMath::multiplyExact);
        l2("multiplyHigh", StrictMath::multiplyHigh);
        l2("unsignedMultiplyHigh", StrictMath::unsignedMultiplyHigh);
        l2("divideExact(long)", StrictMath::divideExact);
        l2("floorDiv(long)", StrictMath::floorDiv);
        l2("floorDivExact(long)", StrictMath::floorDivExact);
        l2("floorMod(long)", StrictMath::floorMod);
        l2("ceilDiv(long)", StrictMath::ceilDiv);
        l2("ceilDivExact(long)", StrictMath::ceilDivExact);
        l2("ceilMod(long)", StrictMath::ceilMod);
        l2("unsignedMultiplyExact(long)", StrictMath::unsignedMultiplyExact);
        li("multiplyExact(long,int)", StrictMath::multiplyExact);
        li("floorDiv(long,int)", StrictMath::floorDiv);
        li("floorMod(long,int)", StrictMath::floorMod);
        li("ceilDiv(long,int)", StrictMath::ceilDiv);
        li("ceilMod(long,int)", StrictMath::ceilMod);
        li("unsignedMultiplyExact(long,int)", StrictMath::unsignedMultiplyExact);
        emit("powExact(long)", 'I', LSPECIALS.length, (r, i, s) -> s ? StrictMath.powExact(LSPECIALS[i], 3) : StrictMath.powExact(l(r, i), e(r, i)));
        emit("unsignedPowExact(long)", 'I', LSPECIALS.length, (r, i, s) -> s ? StrictMath.unsignedPowExact(LSPECIALS[i], 3) : StrictMath.unsignedPowExact(l(r, i), e(r, i)));
        emit("clamp(long,int,int)", 'I', LSPECIALS.length, (r, i, s) -> s ? StrictMath.clamp(LSPECIALS[i], -1000, 1000) : StrictMath.clamp(l(r, i), n(r, i), n(r, i)));
        emit("clamp(long,long,long)", 'I', LSPECIALS.length, (r, i, s) -> s ? StrictMath.clamp(LSPECIALS[i], -1000L, 1000L) : StrictMath.clamp(l(r, i), l(r, i), l(r, i)));
    }

    static void math() throws IOException {
        d1("sin", -1e4, 1e4, TRIG, Math::sin);
        d1("cos", -1e4, 1e4, TRIG, Math::cos);
        d1("tan", -1e4, 1e4, TRIG, Math::tan);
        d1("asin", -1, 1, ZERO, Math::asin);
        d1("acos", -1, 1, ZERO, Math::acos);
        d1("atan", -1e4, 1e4, ONE, Math::atan);
        d1("exp", -745, 710, ZERO, Math::exp);
        d1("expm1", -40, 710, ZERO, Math::expm1);
        d1("log", 0, 1e6, ONE, Math::log);
        d1("log10", 0, 1e6, ONE, Math::log10);
        d1("log1p", -1, 1e6, ZERO, Math::log1p);
        d1("sinh", -711, 711, ZERO, Math::sinh);
        d1("cosh", -711, 711, ZERO, Math::cosh);
        d1("tanh", -30, 30, ZERO, Math::tanh);
        d1("cbrt", -1e6, 1e6, ONE, Math::cbrt);
        d1("sqrt", 0, 1e6, ONE, Math::sqrt);
        d2("atan2", -1e4, 1e4, Math::atan2);
        d2("hypot", -1e6, 1e6, Math::hypot);
        d2("pow", 0, 100, Math::pow);
        d2("IEEEremainder", -1e6, 1e6, Math::IEEEremainder);
    }

    public static void main(String[] args) throws IOException {
        count = Integer.parseInt(args[1]);
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(args[2]), 1 << 16))) {
            out = o;
            argsMode = args[0].equals("math-args");
            if (args[0].equals("strict")) strict(); else math();
        }
    }
}
