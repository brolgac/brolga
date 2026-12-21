import java.util.Random;

/**
 * Floating-point arithmetic and conversions, bit for bit: + - * / % on double and float, and
 * every primitive conversion to and from them. Operands are special values (every pair), then
 * seeded values in four kinds: random bit patterns, values spread over every binary exponent
 * including subnormals, pairs of nearby magnitudes, and values near integers and the limits of
 * int and long. Results go into a digest per operation, through doubleToLongBits and
 * floatToIntBits, so NaN results count as NaN.
 */
public class FloatArithmeticBits {
    static final double[] SPECIALS = {
        0.0, -0.0, Double.MIN_VALUE, -Double.MIN_VALUE, Double.MIN_NORMAL, 0x0.fffffffffffffp-1022,
        Double.MAX_VALUE, -Double.MAX_VALUE, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
        Double.NaN, 1.0, -1.0, 0.5, 3.0, 0.1, 1e308, 0x1p-1074 * 3, 2147483647.5, -2147483648.5,
        9.223372036854775807e18, -9.223372036854775808e18, 0x1.fffffffffffffp52, 16777217.0,
    };
    static final int COUNT = 20000;
    static long h;

    static void mix(double v) {
        h = Long.rotateLeft(h ^ Double.doubleToLongBits(v), 7) * 0x9E3779B97F4A7C15L;
    }

    static void mix(float v) {
        h = Long.rotateLeft(h ^ Float.floatToIntBits(v), 7) * 0x9E3779B97F4A7C15L;
    }

    static void mix(long v) {
        h = Long.rotateLeft(h ^ v, 7) * 0x9E3779B97F4A7C15L;
    }

    static double spread(Random r) {
        long sign = r.nextBoolean() ? Long.MIN_VALUE : 0;
        return Double.longBitsToDouble(sign | ((long) r.nextInt(2047) << 52) | (r.nextLong() & 0xFFFFFFFFFFFFFL));
    }

    static double operand(Random r, int i, double other) {
        switch (i & 3) {
            case 0: return Double.longBitsToDouble(r.nextLong());
            case 1: return spread(r);
            case 2: return other * (1 + (2 * r.nextDouble() - 1) * Math.scalb(1.0, -r.nextInt(60)));
            default: {
                double[] centres = {0, 1, 2147483647.0, -2147483648.0, 9.223372036854775807e18, 16777216.0, 0x1p52, 0x1p53};
                double c = centres[r.nextInt(centres.length)];
                return (r.nextBoolean() ? 1 : -1) * (c + r.nextInt(5) - 2 + r.nextDouble() * (r.nextBoolean() ? 1 : 0));
            }
        }
    }

    interface D2 { double f(double x, double y); }
    interface F2 { float f(float x, float y); }

    static void doubleOp(String name, D2 op) {
        h = 0;
        for (double x : SPECIALS) for (double y : SPECIALS) mix(op.f(x, y));
        long specials = h;
        Random r = new Random(name.hashCode());
        h = 0;
        for (int i = 0; i < COUNT; i++) {
            double x = operand(r, i, 0);
            mix(op.f(x, operand(r, i, x)));
        }
        System.out.println("double " + name + ": " + Long.toHexString(specials) + " " + Long.toHexString(h));
    }

    static void floatOp(String name, F2 op) {
        h = 0;
        for (double x : SPECIALS) for (double y : SPECIALS) mix(op.f((float) x, (float) y));
        long specials = h;
        Random r = new Random(name.hashCode() + 1);
        h = 0;
        for (int i = 0; i < COUNT; i++) {
            float x = (float) operand(r, i, 0);
            if ((i & 3) == 1) x = Float.intBitsToFloat(r.nextInt());
            float y = (i & 3) == 2 ? x * (1 + (float) Math.scalb(2 * r.nextDouble() - 1, -r.nextInt(24))) : (float) operand(r, i, x);
            mix(op.f(x, y));
        }
        System.out.println("float " + name + ": " + Long.toHexString(specials) + " " + Long.toHexString(h));
    }

    static void conversions() {
        Random r = new Random(42);
        long[] hs = new long[10];
        String[] names = {"d2f", "f2d", "d2i", "d2l", "f2i", "f2l", "i2d", "l2d", "i2f", "l2f"};
        for (int i = 0; i < SPECIALS.length + COUNT; i++) {
            double d = i < SPECIALS.length ? SPECIALS[i] : operand(r, i, 0);
            float f = i < SPECIALS.length ? (float) SPECIALS[i] : Float.intBitsToFloat(r.nextInt());
            long l = i < SPECIALS.length ? (long) SPECIALS[i] : ((i & 1) == 0 ? r.nextLong() : r.nextLong() >> r.nextInt(64));
            int n = (int) l;
            h = hs[0]; mix((float) d); hs[0] = h;
            h = hs[1]; mix((double) f); hs[1] = h;
            h = hs[2]; mix((int) d); hs[2] = h;
            h = hs[3]; mix((long) d); hs[3] = h;
            h = hs[4]; mix((int) f); hs[4] = h;
            h = hs[5]; mix((long) f); hs[5] = h;
            h = hs[6]; mix((double) n); hs[6] = h;
            h = hs[7]; mix((double) l); hs[7] = h;
            h = hs[8]; mix((float) n); hs[8] = h;
            h = hs[9]; mix((float) l); hs[9] = h;
        }
        for (int k = 0; k < names.length; k++) System.out.println(names[k] + ": " + Long.toHexString(hs[k]));
    }

    public static void main(String[] args) {
        doubleOp("+", (x, y) -> x + y);
        doubleOp("-", (x, y) -> x - y);
        doubleOp("*", (x, y) -> x * y);
        doubleOp("/", (x, y) -> x / y);
        doubleOp("%", (x, y) -> x % y);
        floatOp("+", (x, y) -> x + y);
        floatOp("-", (x, y) -> x - y);
        floatOp("*", (x, y) -> x * y);
        floatOp("/", (x, y) -> x / y);
        floatOp("%", (x, y) -> x % y);
        conversions();
    }
}
