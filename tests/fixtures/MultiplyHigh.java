import java.util.function.LongBinaryOperator;

/** {@code Math.multiplyHigh} and {@code Math.unsignedMultiplyHigh}, directly and through what calls them. */
public class MultiplyHigh {
    static final long LEFT = 0x123456789ABCDEF1L;
    static final long RIGHT = -0x0FEDCBA987654321L;

    static long signed(long a, long b) {
        return Math.multiplyHigh(a, b);
    }

    static long unsigned(long a, long b) {
        return Math.unsignedMultiplyHigh(a, b);
    }

    static long strictSigned(long a, long b) {
        return StrictMath.multiplyHigh(a, b);
    }

    static long strictUnsigned(long a, long b) {
        return StrictMath.unsignedMultiplyHigh(a, b);
    }

    static void constants() {
        System.out.println("constants " + Math.multiplyHigh(LEFT, RIGHT) + " "
                + Math.unsignedMultiplyHigh(LEFT, RIGHT) + " " + Math.multiplyHigh(-1L, -1L) + " "
                + Math.unsignedMultiplyHigh(-1L, -1L) + " " + Math.multiplyHigh(Long.MIN_VALUE, Long.MIN_VALUE)
                + " " + Math.unsignedMultiplyHigh(Long.MIN_VALUE, -1L));
    }

    static void exact(long a, long b) {
        try {
            System.out.println("exact " + Math.unsignedMultiplyExact(a, b));
        } catch (ArithmeticException e) {
            System.out.println("exact " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        long[] extremes = {
            Long.MIN_VALUE, Long.MIN_VALUE + 1, -0x1_0000_0001L, -0x1_0000_0000L, -0x8000_0000L, -3, -2, -1,
            0, 1, 2, 3, 0x7FFF_FFFFL, 0x8000_0000L, 0xFFFF_FFFFL, 0x1_0000_0000L, 0x1_0000_0001L, 1L << 62,
            Long.MAX_VALUE - 1, Long.MAX_VALUE,
        };
        for (long a : extremes) {
            for (long b : extremes) {
                System.out.println(a + " " + b + " " + signed(a, b) + " " + unsigned(a, b) + " "
                        + strictSigned(a, b) + " " + strictUnsigned(a, b));
            }
        }

        long x = 0x9E3779B97F4A7C15L;
        for (int i = 0; i < 4000; i++) {
            x ^= x << 13;
            x ^= x >>> 7;
            x ^= x << 17;
            long a = x >> (i % 7 * 9);
            x ^= x << 13;
            x ^= x >>> 7;
            x ^= x << 17;
            long b = x >> (i % 5 * 13);
            System.out.println(a + " " + b + " " + signed(a, b) + " " + unsigned(a, b));
        }

        constants();

        LongBinaryOperator[] operators = {
            Math::multiplyHigh, Math::unsignedMultiplyHigh, StrictMath::multiplyHigh,
            StrictMath::unsignedMultiplyHigh,
        };
        for (LongBinaryOperator operator : operators) {
            System.out.println("reference " + operator.applyAsLong(LEFT, RIGHT) + " "
                    + operator.applyAsLong(Long.MIN_VALUE, 3));
        }

        exact(3, 5);
        exact(0xFFFF_FFFFL, 0xFFFF_FFFFL);
        exact(-1L, 1);
        exact(-1L, 2);
        exact(1L << 32, 1L << 32);
    }
}
