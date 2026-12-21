public class PrimitivesAndBitwise {
    static int minDivEdge(int a, int b) {
        return a / b;
    }

    static int minRemEdge(int a, int b) {
        return a % b;
    }

    static long minLongDivEdge(long a, long b) {
        return a / b;
    }

    static double floatMath(double x, double y) {
        double sum = x + y;
        double prod = sum * 1.5;
        double rem = prod % 2.0;
        return rem - 0.25;
    }

    static int compareNaN(double a, double b) {
        int r = 0;
        if (a < b) r |= 1;
        if (a <= b) r |= 2;
        if (a > b) r |= 4;
        if (a >= b) r |= 8;
        if (a == b) r |= 16;
        if (a != b) r |= 32;
        return r;
    }

    public static void main(String[] args) {
        // Signed MIN / -1 edge cases must match JVMS without trapping.
        System.out.println(minDivEdge(-2147483648, -1));
        System.out.println(minRemEdge(-2147483648, -1));
        System.out.println(minLongDivEdge(-9223372036854775808L, -1L));

        // Shifts and bitwise ops
        int neg = -16;
        System.out.println(neg >> 2);
        System.out.println(neg >>> 2);
        System.out.println(1 << 35); // JVM masks shift by 0x1f -> 1 << 3 = 8
        System.out.println(0xF0F0 ^ 0x0FF0);

        // Narrowing conversions
        int big = 0x123480FF;
        System.out.println((int) (byte) big);
        System.out.println((int) (char) big);
        System.out.println((int) (short) big);

        // Floating-point ops, NaN comparisons, and saturating casts
        System.out.println(floatMath(2.5, 1.25));
        double nan = 0.0 / 0.0;
        System.out.println(compareNaN(nan, 1.0));
        System.out.println(compareNaN(nan, nan));
        System.out.println((int) nan);
        System.out.println((int) 1e20);
        System.out.println((int) -1e20);
        System.out.println((long) nan);
        System.out.println((long) 1e30);
        System.out.println((long) -1e30);
        float f = 3.5f;
        System.out.println((int) (f * 4.0f));
    }
}
