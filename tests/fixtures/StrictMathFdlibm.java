import java.util.Random;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleUnaryOperator;

/**
 * The StrictMath functions the API defines by fdlibm's results, bit for bit: special values one
 * by one, then a digest per block of seeded inputs (random bit patterns, a main range, values
 * spread over binary exponents, values near breakpoints). NaN results print through
 * doubleToLongBits, so only NaN-ness counts, not the payload. Also inputs where the libm crate
 * differs from fdlibm, copySign with NaN signs, and scalb into the subnormal range and past
 * scale 2098.
 */
public class StrictMathFdlibm {
    static final double[] SPECIALS = {
        0.0, -0.0, Double.MIN_VALUE, -Double.MIN_VALUE, Double.MIN_NORMAL, -Double.MIN_NORMAL,
        Double.MAX_VALUE, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN,
        1.0, -1.0, 0.5, 2.0, Math.PI / 4, Math.PI / 2, -Math.PI, 0x1p-28, 0x1p-54, 22.0,
        709.78, 710.475, -1.5, 1e300,
    };
    static final double[] TRIG = {Math.PI / 2, Math.PI, 3 * Math.PI / 2, 1e5 * Math.PI, 0x1p20 * Math.PI, 0x1p60};
    static final double[] ONE = {1.0, 0.5, 2.0, Math.sqrt(2)};
    static final double[] ZERO = {0.0, 0.25, 0.5, 1.0, 22.0, 709.78, 710.47};
    static final int BLOCKS = 4;
    static final int BLOCK = 1000;

    static double pow2(int e) {
        return Double.longBitsToDouble((1023L + e) << 52);
    }

    static double spread(Random r, int lo, int hi) {
        long sign = r.nextBoolean() ? Long.MIN_VALUE : 0;
        long exp = 1023L + lo + r.nextInt(hi - lo + 1);
        return Double.longBitsToDouble(sign | (exp << 52) | (r.nextLong() & 0xFFFFFFFFFFFFFL));
    }

    static double input(Random r, int i, double lo, double hi, double[] centres) {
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

    static String hex(double v) {
        return Long.toHexString(Double.doubleToLongBits(v));
    }

    static long mix(long h, double v) {
        return Long.rotateLeft(h ^ Double.doubleToLongBits(v), 7) * 0x9E3779B97F4A7C15L;
    }

    static void unary(String name, DoubleUnaryOperator f, double lo, double hi, double[] centres) {
        StringBuilder sb = new StringBuilder(name).append(':');
        for (double x : SPECIALS) sb.append(' ').append(hex(f.applyAsDouble(x)));
        System.out.println(sb);
        Random r = new Random(name.hashCode());
        sb = new StringBuilder(name).append(" blocks:");
        for (int b = 0; b < BLOCKS; b++) {
            long h = 0;
            for (int i = 0; i < BLOCK; i++) h = mix(h, f.applyAsDouble(input(r, i, lo, hi, centres)));
            sb.append(' ').append(Long.toHexString(h));
        }
        System.out.println(sb);
    }

    static void binary(String name, DoubleBinaryOperator f, double lo, double hi) {
        long h = 0;
        for (double x : SPECIALS) for (double y : SPECIALS) h = mix(h, f.applyAsDouble(x, y));
        StringBuilder sb = new StringBuilder(name).append(" specials: ").append(Long.toHexString(h)).append(" blocks:");
        Random r = new Random(name.hashCode());
        for (int b = 0; b < BLOCKS; b++) {
            h = 0;
            for (int i = 0; i < BLOCK; i++) {
                double x, y;
                switch (i & 3) {
                    case 0: x = Double.longBitsToDouble(r.nextLong()); y = Double.longBitsToDouble(r.nextLong()); break;
                    case 1: x = lo + (hi - lo) * r.nextDouble(); y = lo + (hi - lo) * r.nextDouble(); break;
                    case 2: x = spread(r, -80, 80); y = spread(r, -80, 80); break;
                    default: x = spread(r, -20, 20); y = -x * pow2(55 + r.nextInt(16)) * (1 + r.nextDouble());
                }
                h = mix(h, f.applyAsDouble(x, y));
            }
            sb.append(' ').append(Long.toHexString(h));
        }
        System.out.println(sb);
    }

    public static void main(String[] args) {
        unary("sin", StrictMath::sin, -1e4, 1e4, TRIG);
        unary("cos", StrictMath::cos, -1e4, 1e4, TRIG);
        unary("tan", StrictMath::tan, -1e4, 1e4, TRIG);
        unary("log", StrictMath::log, 0, 1e6, ONE);
        unary("log10", StrictMath::log10, 0, 1e6, ONE);
        unary("log1p", StrictMath::log1p, -1, 1e6, ZERO);
        unary("sinh", StrictMath::sinh, -711, 711, ZERO);
        unary("cosh", StrictMath::cosh, -711, 711, ZERO);
        unary("tanh", StrictMath::tanh, -30, 30, ZERO);
        unary("cbrt", StrictMath::cbrt, -1e6, 1e6, ONE);
        binary("atan2", StrictMath::atan2, -1e4, 1e4);
        binary("hypot", StrictMath::hypot, -1e6, 1e6);

        // Inputs where the libm crate's results differ from fdlibm's.
        StringBuilder known = new StringBuilder("known:");
        for (long x : new long[] {0xbff921fb53844adbL, 0x3ff921fb536212cbL, 0x3ff921fb553a73efL}) {
            known.append(' ').append(hex(StrictMath.tan(Double.longBitsToDouble(x))));
        }
        for (long x : new long[] {0xbfce64d7b26fee15L, 0x4035fff53407c42aL, 0x3de7862a15caf664L}) {
            known.append(' ').append(hex(StrictMath.log1p(Double.longBitsToDouble(x))));
        }
        System.out.println(known);
        System.out.println("atan2(1e300, -1): " + hex(StrictMath.atan2(1e300, -1)));
        System.out.println("copySign(2, NaN): " + StrictMath.copySign(2.0, Double.longBitsToDouble(0xFFF8000000000000L))
                + " " + StrictMath.copySign(2f, Float.intBitsToFloat(0xFFC00000)));
        StringBuilder sb = new StringBuilder("scalb:");
        for (double d : new double[] {0x1.fffffffffffffp-1000, 0x1.0000000000001p-1022, 0x1.8p-1070, 3 * Double.MIN_VALUE, 0x1.123456789abcdp0}) {
            for (int s : new int[] {-30, -53, -54, -60, -75, -76, -100, 54, 1100}) sb.append(' ').append(hex(StrictMath.scalb(d, s)));
        }
        sb.append(" |");
        for (double d : new double[] {Double.MAX_VALUE, 0x1.8p1023, 0x1p1023}) {
            for (int s : new int[] {-2097, -2098, -2099, -2100, -2101, -2150}) sb.append(' ').append(hex(StrictMath.scalb(d, s)));
        }
        System.out.println(sb);
    }
}
