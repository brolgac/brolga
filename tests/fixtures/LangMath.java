// java.lang.Math and StrictMath. Exact functions print their results bit for bit. Transcendental
// functions print results rounded to float, because the JDK allows them an error of an ulp or more
// and HotSpot's Math intrinsics differ from fdlibm. Their special values print bit for bit.
public class LangMath {
    interface Op {
        long run();
    }

    interface D1 {
        double run(double x);
    }

    interface D2 {
        double run(double x, double y);
    }

    static final double NAN = 0.0 / 0.0;
    static final double INF = 1.0 / 0.0;
    static final double[] SPECIAL = {0.0, -0.0, 1.0, -1.0, 0.5, -0.5, 1.5, -1.5, 2.5, -2.5, 0.49999999999999994,
        4503599627370497.0, -4503599627370497.0, 1e300, -1e300, Double.MIN_VALUE, -Double.MIN_VALUE,
        Double.MAX_VALUE, -Double.MAX_VALUE, Double.MIN_NORMAL, INF, -INF, NAN, 9.223372036854776E18,
        -9.223372036854776E18, 2.147483647E9, 2.1474836475E9, -2.1474836485E9, 0.1, 3.0, 100.0};
    static final float[] FSPECIAL = {0.0f, -0.0f, 1.0f, -1.0f, 0.5f, -0.5f, 2.5f, -2.5f, 0.49999997f,
        8388609.0f, Float.MIN_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, 1.0f / 0.0f, -1.0f / 0.0f, 0.0f / 0.0f,
        2.14748365E9f, -2.14748365E9f, 0.1f};

    static void d(String label, double v) {
        System.out.println(label + " " + Double.doubleToLongBits(v));
    }

    static void f(String label, float v) {
        System.out.println(label + " " + Float.floatToIntBits(v));
    }

    static void t(String label, double v) {
        System.out.println(label + " ~" + Float.floatToIntBits((float) v));
    }

    static void ex(String label, Op op) {
        try {
            System.out.println(label + " = " + op.run());
        } catch (ArithmeticException e) {
            System.out.println(label + " ArithmeticException " + e.getMessage());
        } catch (IllegalArgumentException e) {
            System.out.println(label + " IllegalArgumentException " + e.getMessage());
        }
    }

    static void exactFunctions() {
        for (int i = 0; i < SPECIAL.length; i++) {
            double x = SPECIAL[i];
            String p = "x" + i;
            d(p + " sqrt", Math.sqrt(x));
            d(p + " floor", Math.floor(x));
            d(p + " ceil", Math.ceil(x));
            d(p + " rint", Math.rint(x));
            d(p + " abs", Math.abs(x));
            d(p + " signum", Math.signum(x));
            d(p + " ulp", Math.ulp(x));
            d(p + " nextUp", Math.nextUp(x));
            d(p + " nextDown", Math.nextDown(x));
            d(p + " nextAfter", Math.nextAfter(x, 0.0));
            System.out.println(p + " getExponent " + Math.getExponent(x));
            System.out.println(p + " round " + Math.round(x));
            d(p + " scalb", Math.scalb(x, 3));
            d(p + " scalbDown", Math.scalb(x, -1080));
            d(p + " copySign", Math.copySign(x, -1.0));
            d(p + " toRadians", Math.toRadians(x));
            d(p + " toDegrees", Math.toDegrees(x));
            for (int j = 0; j < SPECIAL.length; j += 3) {
                double y = SPECIAL[j];
                String q = p + " y" + j;
                d(q + " min", Math.min(x, y));
                d(q + " max", Math.max(x, y));
                d(q + " fma", Math.fma(x, y, 1.0));
                d(q + " hypot", Math.hypot(x, y));
                d(q + " rem", Math.IEEEremainder(x, y));
            }
        }
        for (int i = 0; i < FSPECIAL.length; i++) {
            float x = FSPECIAL[i];
            String p = "f" + i;
            f(p + " abs", Math.abs(x));
            f(p + " signum", Math.signum(x));
            f(p + " ulp", Math.ulp(x));
            f(p + " nextUp", Math.nextUp(x));
            f(p + " nextDown", Math.nextDown(x));
            f(p + " nextAfter", Math.nextAfter(x, 1.0));
            f(p + " scalb", Math.scalb(x, -130));
            f(p + " copySign", Math.copySign(x, -0.0f));
            System.out.println(p + " getExponent " + Math.getExponent(x));
            System.out.println(p + " round " + Math.round(x));
            for (int j = 0; j < FSPECIAL.length; j += 2) {
                float y = FSPECIAL[j];
                f(p + " f" + j + " min", Math.min(x, y));
                f(p + " f" + j + " max", Math.max(x, y));
                f(p + " f" + j + " fma", Math.fma(x, y, -1.0f));
            }
        }
        d("fma exact", Math.fma(0.1, 10.0, -1.0));
        d("fma tiny", Math.fma(0x1p-1000, 0x1p-74, 0x1p-1074));
        d("fma huge", Math.fma(0x1p1000, 0x1p30, -0x1p1023));
    }

    static void integerFunctions() {
        int[] ints = {0, 1, -1, 7, -7, 3, -3, Integer.MAX_VALUE, Integer.MIN_VALUE, 46341, -46341};
        long[] longs = {0L, 1L, -1L, 7L, -7L, Long.MAX_VALUE, Long.MIN_VALUE, 3037000500L, -3037000500L,
            0x123456789ABCDEFL};
        for (int a : ints) {
            System.out.println("abs " + a + " " + Math.abs(a));
            ex("absExact " + a, () -> Math.absExact(a));
            ex("negateExact " + a, () -> Math.negateExact(a));
            ex("incrementExact " + a, () -> Math.incrementExact(a));
            ex("decrementExact " + a, () -> Math.decrementExact(a));
            for (int b : ints) {
                String p = a + "," + b;
                System.out.println("min/max " + p + " " + Math.min(a, b) + " " + Math.max(a, b));
                System.out.println("multiplyFull " + p + " " + Math.multiplyFull(a, b));
                ex("addExact " + p, () -> Math.addExact(a, b));
                ex("subtractExact " + p, () -> Math.subtractExact(a, b));
                ex("multiplyExact " + p, () -> Math.multiplyExact(a, b));
                if (b != 0) {
                    System.out.println("floorDiv " + p + " " + Math.floorDiv(a, b) + " " + Math.floorMod(a, b));
                    System.out.println("ceilDiv " + p + " " + Math.ceilDiv(a, b) + " " + Math.ceilMod(a, b));
                    System.out.println("floorDivLongInt " + p + " " + Math.floorDiv((long) a, b) + " "
                        + Math.floorMod((long) a, b) + " " + Math.ceilDiv((long) a, b) + " " + Math.ceilMod((long) a, b));
                    ex("divideExact " + p, () -> Math.divideExact(a, b));
                    ex("floorDivExact " + p, () -> Math.floorDivExact(a, b));
                    ex("ceilDivExact " + p, () -> Math.ceilDivExact(a, b));
                }
            }
            ex("clamp " + a, () -> Math.clamp((long) a * 3, -10, 10));
        }
        ex("clamp bad", () -> Math.clamp(5L, 10, 1));
        ex("clamp long bad", () -> Math.clamp(5L, 10L, 1L));
        for (long a : longs) {
            ex("toIntExact " + a, () -> Math.toIntExact(a));
            ex("absExact " + a, () -> Math.absExact(a));
            ex("negateExact " + a, () -> Math.negateExact(a));
            ex("incrementExact " + a, () -> Math.incrementExact(a));
            ex("decrementExact " + a, () -> Math.decrementExact(a));
            System.out.println("clamp " + a + " " + Math.clamp(a, -5L, 5L) + " " + Math.clamp(a, -5, 5));
            for (long b : longs) {
                String p = a + "," + b;
                System.out.println("high " + p + " " + Math.multiplyHigh(a, b) + " " + Math.unsignedMultiplyHigh(a, b));
                ex("addExact " + p, () -> Math.addExact(a, b));
                ex("subtractExact " + p, () -> Math.subtractExact(a, b));
                ex("multiplyExact " + p, () -> Math.multiplyExact(a, b));
                ex("multiplyExactInt " + p, () -> Math.multiplyExact(a, (int) b));
                if (b != 0) {
                    System.out.println("floorDiv " + p + " " + Math.floorDiv(a, b) + " " + Math.floorMod(a, b));
                    System.out.println("ceilDiv " + p + " " + Math.ceilDiv(a, b) + " " + Math.ceilMod(a, b));
                    ex("divideExact " + p, () -> Math.divideExact(a, b));
                    ex("floorDivExact " + p, () -> Math.floorDivExact(a, b));
                    ex("ceilDivExact " + p, () -> Math.ceilDivExact(a, b));
                }
            }
        }
        int[] bases = {0, 1, -1, 2, -2, 3, 10, -10, 46340, 65535, 65536, Integer.MAX_VALUE, Integer.MIN_VALUE, -1 >>> 1};
        int[] exponents = {0, 1, 2, 3, 15, 16, 30, 31, 32, 33, 62, 63, 64, Integer.MAX_VALUE, -1};
        for (int x : bases) {
            for (int n : exponents) {
                String p = x + "^" + n;
                ex("powExact int " + p, () -> Math.powExact(x, n));
                ex("powExact long " + p, () -> Math.powExact((long) x, n));
                ex("unsignedPowExact int " + p, () -> Math.unsignedPowExact(x, n));
                ex("unsignedPowExact long " + p, () -> StrictMath.unsignedPowExact((long) x, n));
            }
            for (int y : bases) {
                String p = x + "*" + y;
                ex("unsignedMultiplyExact int " + p, () -> Math.unsignedMultiplyExact(x, y));
                ex("unsignedMultiplyExact long,int " + p, () -> Math.unsignedMultiplyExact((long) x * 65537, y));
                ex("unsignedMultiplyExact long " + p, () -> StrictMath.unsignedMultiplyExact((long) x << 20, (long) y << 12));
            }
        }
        try {
            System.out.println(Math.floorMod(1, 0));
        } catch (ArithmeticException e) {
            System.out.println("floorMod by zero " + e.getMessage());
        }
    }

    static void clampFloating() {
        double[] values = {-3.0, 0.0, -0.0, 7.5, NAN, INF};
        for (double v : values) {
            d("clamp " + v, Math.clamp(v, -1.0, 2.0));
            d("clampZero " + v, Math.clamp(v, -0.0, 0.0));
            f("clampF " + v, Math.clamp((float) v, -1.0f, 2.0f));
        }
        double[][] bad = {{NAN, 1.0}, {1.0, NAN}, {NAN, NAN}, {2.0, 1.0}, {0.0, -0.0}};
        for (double[] b : bad) {
            try {
                Math.clamp(0.5, b[0], b[1]);
                System.out.println("no exception");
            } catch (IllegalArgumentException e) {
                System.out.println("clamp " + e.getMessage());
            }
            try {
                Math.clamp(0.5f, (float) b[0], (float) b[1]);
                System.out.println("no exception");
            } catch (IllegalArgumentException e) {
                System.out.println("clampF " + e.getMessage());
            }
        }
    }

    static boolean special(double x) {
        return x == 0.0 || x != x || x == INF || x == -INF;
    }

    /** Bit for bit when every input is a zero, an infinity or NaN; rounded to float otherwise. */
    static void s(String label, boolean exact, double v) {
        if (exact) {
            d(label, v);
        } else {
            t(label, v);
        }
    }

    static void transcendentalSpecialValues() {
        double[] xs = {0.0, -0.0, 1.0, -1.0, INF, -INF, NAN, 2.0, 0.5, -0.5, 1e-300, 710.0, -746.0, 1e300};
        for (int i = 0; i < xs.length; i++) {
            double x = xs[i];
            boolean e = special(x);
            String p = "s" + i;
            s(p + " sin", e, Math.sin(x));
            s(p + " cos", e, Math.cos(x));
            s(p + " tan", e, Math.tan(x));
            s(p + " asin", e, Math.asin(x));
            s(p + " acos", e, Math.acos(x));
            s(p + " atan", e, Math.atan(x));
            s(p + " exp", e, Math.exp(x));
            s(p + " log", e, Math.log(x));
            s(p + " log10", e, Math.log10(x));
            s(p + " cbrt", e, Math.cbrt(x));
            s(p + " sinh", e, Math.sinh(x));
            s(p + " cosh", e, Math.cosh(x));
            s(p + " tanh", e, Math.tanh(x));
            s(p + " expm1", e, Math.expm1(x));
            s(p + " log1p", e, Math.log1p(x));
            for (int j = 0; j < xs.length; j++) {
                double y = xs[j];
                boolean both = e || special(y);
                s(p + " s" + j + " pow", both, Math.pow(x, y));
                s(p + " s" + j + " atan2", e && special(y), Math.atan2(x, y));
            }
        }
        d("exp 0", Math.exp(0.0));
        d("log 1", Math.log(1.0));
        d("log -1", Math.log(-1.0));
        d("log10 1000", Math.log10(1000.0));
        d("pow 2 10", Math.pow(2.0, 10.0));
        d("pow -2 3", Math.pow(-2.0, 3.0));
        d("pow -8 1/3", Math.pow(-8.0, 1.0 / 3));
        d("pow 1 nan", Math.pow(1.0, NAN));
        d("cbrt 27", Math.cbrt(27.0));
        d("cbrt -8", Math.cbrt(-8.0));
        d("hypot 3 4", Math.hypot(3.0, 4.0));
        d("hypot inf nan", Math.hypot(INF, NAN));
        d("hypot nan 1", Math.hypot(NAN, 1.0));
        d("tanh 1000", Math.tanh(1000.0));
        d("sinh -1000", Math.sinh(-1000.0));
        d("expm1 -1000", Math.expm1(-1000.0));
        d("asin 2", Math.asin(2.0));
    }

    static void transcendentalValues() {
        long state = 0x2545F4914F6CDD1DL;
        for (int i = 0; i < 400; i++) {
            state ^= state << 13;
            state ^= state >>> 7;
            state ^= state << 17;
            double u = (state >>> 11) * 0x1.0p-53;
            double x = i % 2 == 0 ? u * 20 - 10 : u * 2 - 1;
            double y = (i % 3) * 0.75 - 0.5;
            String p = "v" + i;
            t(p + " sin", Math.sin(x));
            t(p + " cos", Math.cos(x));
            t(p + " tan", Math.tan(x));
            t(p + " asin", Math.asin(x));
            t(p + " acos", Math.acos(x));
            t(p + " atan", Math.atan(x));
            t(p + " exp", Math.exp(x));
            t(p + " log", Math.log(Math.abs(x)));
            t(p + " log10", Math.log10(Math.abs(x)));
            t(p + " cbrt", Math.cbrt(x));
            t(p + " sinh", Math.sinh(x));
            t(p + " cosh", Math.cosh(x));
            t(p + " tanh", Math.tanh(x));
            t(p + " expm1", Math.expm1(x * 1e-6));
            t(p + " log1p", Math.log1p(x * 1e-6));
            t(p + " pow", Math.pow(Math.abs(x), y));
            t(p + " atan2", Math.atan2(x, y));
            t(p + " hypot", Math.hypot(x, y));
            t(p + " strict sin", StrictMath.sin(x));
            t(p + " strict exp", StrictMath.exp(x));
            d(p + " strict sqrt", StrictMath.sqrt(Math.abs(x)));
            d(p + " strict floorMod", StrictMath.floorMod((long) (x * 1e6), 7L));
        }
    }

    static void random() {
        boolean inRange = true;
        boolean varies = false;
        double first = Math.random();
        for (int i = 0; i < 1000; i++) {
            double r = Math.random();
            inRange &= r >= 0.0 && r < 1.0;
            varies |= r != first;
        }
        System.out.println("random in range " + inRange + " varies " + varies);
    }

    // Every ordered pair of signed zeros and NaN for min and max, and abs of NaNs whose sign bit is
    // set, which the JDK defines by bits.
    static void signedZerosAndNaNSigns() {
        double[] zs = {0.0, -0.0, NAN, 1.0};
        for (int i = 0; i < zs.length; i++) {
            for (int j = 0; j < zs.length; j++) {
                d("zero min " + i + " " + j, Math.min(zs[i], zs[j]));
                d("zero max " + i + " " + j, Math.max(zs[i], zs[j]));
                f("zero fmin " + i + " " + j, Math.min((float) zs[i], (float) zs[j]));
                f("zero fmax " + i + " " + j, Math.max((float) zs[i], (float) zs[j]));
            }
        }
        d("literal min", Math.min(0.0, -0.0));
        d("literal max", Math.max(-0.0, 0.0));
        double negNaN = Double.longBitsToDouble(0xfff8000000000001L);
        float negFNaN = Float.intBitsToFloat(0xffc00001);
        System.out.println("abs negative NaN " + Long.toHexString(Double.doubleToRawLongBits(Math.abs(negNaN))));
        System.out.println("fabs negative NaN " + Integer.toHexString(Float.floatToRawIntBits(Math.abs(negFNaN))));
        System.out.println("abs -0.0 " + Long.toHexString(Double.doubleToRawLongBits(Math.abs(zs[1]))));
        // Method references call the library bodies, not the instructions.
        D1 absRef = Math::abs;
        D2 minRef = Math::min;
        D2 maxRef = Math::max;
        System.out.println("abs ref negative NaN " + Long.toHexString(Double.doubleToRawLongBits(absRef.run(negNaN))));
        d("min ref zeros", minRef.run(zs[0], zs[1]));
        d("max ref zeros", maxRef.run(zs[1], zs[0]));
        d("min ref NaN", minRef.run(zs[3], zs[2]));
    }

    public static void main(String[] args) {
        d("E", Math.E);
        d("PI", Math.PI);
        d("TAU", Math.TAU);
        d("strict PI", StrictMath.PI);
        exactFunctions();
        signedZerosAndNaNSigns();
        integerFunctions();
        clampFloating();
        transcendentalSpecialValues();
        transcendentalValues();
        random();
    }
}
