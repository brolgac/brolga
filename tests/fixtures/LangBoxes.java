// Byte, Short and Number, and the Integer, Long, Float and Double members they rely on.
public class LangBoxes {
    interface Parse {
        Object run();
    }

    static void parse(String label, Parse op) {
        try {
            System.out.println(label + " = " + op.run());
        } catch (NumberFormatException e) {
            System.out.println(label + " NumberFormatException " + e.getMessage());
        }
    }

    static final class Ratio extends Number {
        private final int num;
        private final int den;

        Ratio(int num, int den) {
            this.num = num;
            this.den = den;
        }

        @Override
        public int intValue() {
            return num / den;
        }

        @Override
        public long longValue() {
            return num / den;
        }

        @Override
        public float floatValue() {
            return (float) num / den;
        }

        @Override
        public double doubleValue() {
            return (double) num / den;
        }

        @Override
        public String toString() {
            return num + "/" + den;
        }
    }

    static void describe(Number n) {
        System.out.println(n + ": " + n.byteValue() + " " + n.shortValue() + " " + n.intValue() + " "
            + n.longValue() + " " + n.floatValue() + " " + n.doubleValue());
    }

    static void caches() {
        Byte a = 127;
        Byte b = Byte.valueOf((byte) 127);
        Byte c = -128;
        System.out.println("byte cache " + (a == b) + " " + (c == Byte.valueOf((byte) -128)));
        Short s1 = 127;
        Short s2 = 127;
        Short s3 = 128;
        Short s4 = 128;
        Short s5 = -128;
        Short s6 = -129;
        Short s7 = -129;
        System.out.println("short cache " + (s1 == s2) + " " + (s3 == s4) + " " + (s5 == Short.valueOf((short) -128))
            + " " + (s6 == s7) + " " + s3.equals(s4) + " " + s6.equals(s7));
        System.out.println("constants " + Byte.MIN_VALUE + " " + Byte.MAX_VALUE + " " + Byte.SIZE + " " + Byte.BYTES
            + " " + Short.MIN_VALUE + " " + Short.MAX_VALUE + " " + Short.SIZE + " " + Short.BYTES);
        System.out.println("int constants " + Integer.MIN_VALUE + " " + Integer.MAX_VALUE + " " + Long.MIN_VALUE + " "
            + Long.MAX_VALUE + " " + Integer.SIZE + " " + Long.BYTES);
    }

    static void parsing() {
        String[] inputs = {"0", "127", "-128", "128", "-129", "+5", "-", "+", "", " 1", "1 ", "12a", "7f", "-7F",
            "zz", "Zz", "32767", "-32768", "32768", "2147483647", "-2147483648", "2147483648", "-2147483649",
            "99999999999", "0x10", "1_000"};
        int[] radixes = {10, 16, 36, 2, 1, 37};
        for (String s : inputs) {
            for (int radix : radixes) {
                String p = "\"" + s + "\" r" + radix;
                parse("parseByte " + p, () -> Byte.parseByte(s, radix));
                parse("parseShort " + p, () -> Short.parseShort(s, radix));
                parse("parseInt " + p, () -> Integer.parseInt(s, radix));
            }
            parse("parseByte " + s, () -> Byte.parseByte(s));
            parse("valueOf byte " + s, () -> Byte.valueOf(s));
            parse("valueOf short " + s, () -> Short.valueOf(s, 16));
            parse("new Byte " + s, () -> new Byte(s));
            parse("new Short " + s, () -> new Short(s));
            parse("Integer.valueOf " + s, () -> Integer.valueOf(s));
        }
        parse("parseByte null", () -> Byte.parseByte(null));
        parse("parseInt null", () -> Integer.parseInt(null, 10));
        String[] decodes = {"0", "-0", "010", "0x7f", "0X80", "#7F", "-0x80", "-#81", "+12", "-", "0x", "#",
            "08", "0x-1", "-+1", "+-1", "--1", "32767", "-32768", "0x8000", "-0x80000000", "0x80000000",
            "2147483647", "0"};
        for (String s : decodes) {
            parse("decode byte " + s, () -> Byte.decode(s));
            parse("decode short " + s, () -> Short.decode(s));
            parse("decode int " + s, () -> Integer.decode(s));
        }
        parse("decode empty", () -> Integer.decode(""));
        parse("decode byte empty", () -> Byte.decode(""));
    }

    static void operations() {
        byte[] bytes = {0, 1, -1, 127, -128, 64, -64};
        for (byte x : bytes) {
            Byte bx = x;
            System.out.println("byte " + x + " " + Byte.toString(x) + " " + bx + " " + Byte.hashCode(x) + " "
                + bx.hashCode() + " " + Byte.toUnsignedInt(x) + " " + Byte.toUnsignedLong(x));
            for (byte y : bytes) {
                Byte by = y;
                System.out.println("  vs " + y + " " + Byte.compare(x, y) + " " + Byte.compareUnsigned(x, y) + " "
                    + bx.compareTo(by) + " " + bx.equals(by) + " " + bx.equals((int) y));
            }
        }
        short[] shorts = {0, 1, -1, 32767, -32768, 255, -256, 0x1234};
        for (short x : shorts) {
            Short sx = x;
            System.out.println("short " + x + " " + Short.toString(x) + " " + sx + " " + Short.hashCode(x) + " "
                + sx.hashCode() + " " + Short.toUnsignedInt(x) + " " + Short.toUnsignedLong(x) + " "
                + Short.reverseBytes(x));
            for (short y : shorts) {
                Short sy = y;
                System.out.println("  vs " + y + " " + Short.compare(x, y) + " " + Short.compareUnsigned(x, y) + " "
                    + sx.compareTo(sy) + " " + sx.equals(sy));
            }
        }
        Object o = Byte.valueOf((byte) 3);
        System.out.println("instanceof " + (o instanceof Number) + " " + (o instanceof Comparable)
            + " " + (o instanceof Short) + " " + (o instanceof java.io.Serializable));
    }

    static void numbers() {
        Number[] numbers = {Byte.valueOf((byte) -3), Short.valueOf((short) 1000), Integer.valueOf(300),
            Integer.valueOf(-70000), Long.valueOf(5000000000L), Float.valueOf(3.75f), Float.valueOf(-1e10f),
            Double.valueOf(-2.5), Double.valueOf(1e300), new Ratio(7, 2)};
        for (Number n : numbers) {
            describe(n);
        }
    }

    static void floating() {
        double[] ds = {0.0, -0.0, 1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
            Double.MAX_VALUE, Double.MIN_VALUE, Double.MIN_NORMAL};
        for (double x : ds) {
            System.out.println("double " + x + " " + Double.isNaN(x) + " " + Double.isInfinite(x) + " "
                + Double.isFinite(x) + " " + Double.doubleToLongBits(x) + " " + Double.doubleToRawLongBits(x)
                + " " + Double.valueOf(x).isNaN() + " " + Double.valueOf(x).isInfinite());
            for (double y : ds) {
                System.out.println("  compare " + y + " " + Double.compare(x, y));
            }
        }
        float[] fs = {0.0f, -0.0f, 1.0f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
            Float.MAX_VALUE, Float.MIN_VALUE, Float.MIN_NORMAL};
        for (float x : fs) {
            System.out.println("float " + x + " " + Float.isNaN(x) + " " + Float.isInfinite(x) + " "
                + Float.isFinite(x) + " " + Float.floatToIntBits(x) + " " + Float.floatToRawIntBits(x)
                + " " + Float.valueOf(x).isNaN() + " " + Float.valueOf(x).isInfinite());
            for (float y : fs) {
                System.out.println("  compare " + y + " " + Float.compare(x, y));
            }
        }
        System.out.println("bits " + Double.longBitsToDouble(0x400921FB54442D18L) + " "
            + Float.intBitsToFloat(0x40490FDB) + " " + Double.doubleToRawLongBits(Double.longBitsToDouble(-1L))
            + " " + Float.floatToRawIntBits(Float.intBitsToFloat(0x7fc01234)));
        System.out.println("float constants " + Double.MAX_EXPONENT + " " + Double.MIN_EXPONENT + " "
            + Float.MAX_EXPONENT + " " + Float.MIN_EXPONENT + " " + Double.SIZE + " " + Float.BYTES);
        long[] longs = {0L, 1L, -1L, Long.MIN_VALUE, Long.MAX_VALUE, 0x100000000L, 255L};
        for (long x : longs) {
            System.out.println("long " + x + " " + Long.numberOfLeadingZeros(x));
            for (long y : longs) {
                System.out.println("  unsigned " + y + " " + Long.compareUnsigned(x, y));
            }
        }
        int[] ints = {0, 1, -1, Integer.MIN_VALUE, Integer.MAX_VALUE, 0x10000, 255};
        for (int x : ints) {
            System.out.println("int " + x + " " + Integer.numberOfLeadingZeros(x));
        }
    }

    static void formatting() {
        double[] ds = {1e7, 9999999.999999998, 1e-3, 9.999999999999998E-4, 1e-4, 100.0, 0.5, 123456.789,
            2e23, 1e23, 5e-324, 1e21, 1e22, 0.1 + 0.2, 1.0 / 3, -1e-10, 4.35, 2.0E-3};
        for (double v : ds) {
            System.out.println("d " + v + " " + (float) v);
        }
        long state = 0x9E3779B97F4A7C15L;
        for (int i = 0; i < 3000; i++) {
            state ^= state << 13;
            state ^= state >>> 7;
            state ^= state << 17;
            double d = Double.longBitsToDouble(state);
            float f = Float.intBitsToFloat((int) state);
            double scaled = (state >>> 11) * 0x1.0p-53 * Math.scalb(1.0, (int) (state % 40));
            System.out.println(i + " " + d + " " + f + " " + scaled + " " + (float) scaled);
        }
    }

    public static void main(String[] args) {
        formatting();
        caches();
        parsing();
        operations();
        numbers();
        floating();
    }
}
