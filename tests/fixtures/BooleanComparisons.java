/**
 * Comparisons kept as a boolean: every operator on int, long, float and double, reference and
 * null comparisons, instanceof, negation, bitwise combinations, and values kept in a field,
 * an array or returned. Float and double tables hold NaN, both zeros, both infinities, the
 * smallest subnormal, the smallest normal and the largest finite value.
 */
public class BooleanComparisons {
    interface Shape {}
    static final class Box implements Shape { final int id; Box(int id) { this.id = id; } }
    static final class Other {}

    static boolean int_lt(int a, int b) { boolean r = a < b; return r; }
    static boolean int_le(int a, int b) { boolean r = a <= b; return r; }
    static boolean int_gt(int a, int b) { boolean r = a > b; return r; }
    static boolean int_ge(int a, int b) { boolean r = a >= b; return r; }
    static boolean int_eq(int a, int b) { boolean r = a == b; return r; }
    static boolean int_ne(int a, int b) { boolean r = a != b; return r; }
    static boolean int_notLt(int a, int b) { return !(a < b); }
    static boolean int_and(int a, int b, int c) { return (a < b) & (b <= c); }
    static boolean int_or(int a, int b, int c) { return (a > b) | (a == c); }
    static boolean int_xor(int a, int b, int c) { return (a != b) ^ (b >= c); }

    static boolean long_lt(long a, long b) { boolean r = a < b; return r; }
    static boolean long_le(long a, long b) { boolean r = a <= b; return r; }
    static boolean long_gt(long a, long b) { boolean r = a > b; return r; }
    static boolean long_ge(long a, long b) { boolean r = a >= b; return r; }
    static boolean long_eq(long a, long b) { boolean r = a == b; return r; }
    static boolean long_ne(long a, long b) { boolean r = a != b; return r; }
    static boolean long_notLt(long a, long b) { return !(a < b); }
    static boolean long_and(long a, long b, long c) { return (a < b) & (b <= c); }
    static boolean long_or(long a, long b, long c) { return (a > b) | (a == c); }
    static boolean long_xor(long a, long b, long c) { return (a != b) ^ (b >= c); }

    static boolean float_lt(float a, float b) { boolean r = a < b; return r; }
    static boolean float_le(float a, float b) { boolean r = a <= b; return r; }
    static boolean float_gt(float a, float b) { boolean r = a > b; return r; }
    static boolean float_ge(float a, float b) { boolean r = a >= b; return r; }
    static boolean float_eq(float a, float b) { boolean r = a == b; return r; }
    static boolean float_ne(float a, float b) { boolean r = a != b; return r; }
    static boolean float_notLt(float a, float b) { return !(a < b); }
    static boolean float_and(float a, float b, float c) { return (a < b) & (b <= c); }
    static boolean float_or(float a, float b, float c) { return (a > b) | (a == c); }
    static boolean float_xor(float a, float b, float c) { return (a != b) ^ (b >= c); }

    static boolean double_lt(double a, double b) { boolean r = a < b; return r; }
    static boolean double_le(double a, double b) { boolean r = a <= b; return r; }
    static boolean double_gt(double a, double b) { boolean r = a > b; return r; }
    static boolean double_ge(double a, double b) { boolean r = a >= b; return r; }
    static boolean double_eq(double a, double b) { boolean r = a == b; return r; }
    static boolean double_ne(double a, double b) { boolean r = a != b; return r; }
    static boolean double_notLt(double a, double b) { return !(a < b); }
    static boolean double_and(double a, double b, double c) { return (a < b) & (b <= c); }
    static boolean double_or(double a, double b, double c) { return (a > b) | (a == c); }
    static boolean double_xor(double a, double b, double c) { return (a != b) ^ (b >= c); }

    static boolean refEq(Object a, Object b) { boolean r = a == b; return r; }
    static boolean refNe(Object a, Object b) { boolean r = a != b; return r; }
    static boolean isNull(Object o) { boolean r = o == null; return r; }
    static boolean nonNull(Object o) { boolean r = o != null; return r; }
    static boolean isShape(Object o) { boolean r = o instanceof Shape; return r; }
    static boolean isBox(Object o) { boolean r = o instanceof Box; return r; }
    static boolean isBoxArray(Object o) { boolean r = o instanceof Box[]; return r; }
    static boolean notIsShape(Object o) { return !(o instanceof Shape); }
    static boolean notFlag(boolean flag) { boolean r = !flag; return r; }
    static boolean andRef(Object a, Object b) { return (a == null) & (b != null); }
    static boolean orRef(Object a, Object b) { return (a instanceof Shape) | (b == null); }
    static boolean xorRef(Object a, Object b) { return (a instanceof Box) ^ (b instanceof Shape); }

    static boolean field;
    static final boolean[] slots = new boolean[4];

    static boolean inFieldInt(int a, int b) { field = a < b; return field; }
    static boolean inFieldDouble(double a, double b) { field = a <= b; return field; }
    static boolean inArrayFloat(float a, float b) { slots[0] = a > b; slots[1] = a != b; return slots[0]; }
    static boolean inArrayLong(long a, long b) { slots[2] = a >= b; slots[3] = a == b; return slots[3]; }

    static char bit(boolean v) { return v ? '1' : '0'; }

    static void ints() {
        int[] values = {Integer.MIN_VALUE, -2, -1, 0, 1, 2, Integer.MAX_VALUE};
        for (int a : values) {
            StringBuilder cells = new StringBuilder();
            for (int b : values) {
                cells.append(bit(int_lt(a, b))).append(bit(int_le(a, b))).append(bit(int_gt(a, b)))
                        .append(bit(int_ge(a, b))).append(bit(int_eq(a, b))).append(bit(int_ne(a, b)))
                        .append(bit(int_notLt(a, b)));
            }
            System.out.println("int " + cells);
        }
        for (int i = 0; i < values.length; i++) {
            int a = values[i], b = values[(i + 1) % values.length], c = values[(i + 2) % values.length];
            System.out.println("int comb " + bit(int_and(a, b, c)) + bit(int_or(a, b, c)) + bit(int_xor(a, b, c)));
        }
    }

    static void longs() {
        long[] values = {Long.MIN_VALUE, Long.MIN_VALUE + 1, Integer.MIN_VALUE, -1, 0, 1, Integer.MAX_VALUE, Long.MAX_VALUE - 1, Long.MAX_VALUE};
        for (long a : values) {
            StringBuilder cells = new StringBuilder();
            for (long b : values) {
                cells.append(bit(long_lt(a, b))).append(bit(long_le(a, b))).append(bit(long_gt(a, b)))
                        .append(bit(long_ge(a, b))).append(bit(long_eq(a, b))).append(bit(long_ne(a, b)))
                        .append(bit(long_notLt(a, b)));
            }
            System.out.println("long " + cells);
        }
        for (int i = 0; i < values.length; i++) {
            long a = values[i], b = values[(i + 1) % values.length], c = values[(i + 2) % values.length];
            System.out.println("long comb " + bit(long_and(a, b, c)) + bit(long_or(a, b, c)) + bit(long_xor(a, b, c)));
        }
    }

    static void floats() {
        float[] values = {Float.NaN, 0.0f, -0.0f, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.MIN_VALUE, -Float.MIN_VALUE, Float.MIN_NORMAL, -Float.MIN_NORMAL, Float.MAX_VALUE, -Float.MAX_VALUE};
        for (float a : values) {
            StringBuilder cells = new StringBuilder();
            for (float b : values) {
                cells.append(bit(float_lt(a, b))).append(bit(float_le(a, b))).append(bit(float_gt(a, b)))
                        .append(bit(float_ge(a, b))).append(bit(float_eq(a, b))).append(bit(float_ne(a, b)))
                        .append(bit(float_notLt(a, b))).append(bit(notFlag(float_lt(a, b))));
            }
            System.out.println("float " + cells);
        }
        for (int i = 0; i < values.length; i++) {
            float a = values[i], b = values[(i + 1) % values.length], c = values[(i + 2) % values.length];
            System.out.println("float comb " + bit(float_and(a, b, c)) + bit(float_or(a, b, c)) + bit(float_xor(a, b, c)));
        }
    }

    static void doubles() {
        double[] values = {Double.NaN, 0.0, -0.0, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.MIN_VALUE, -Double.MIN_VALUE, Double.MIN_NORMAL, -Double.MIN_NORMAL, Double.MAX_VALUE, -Double.MAX_VALUE};
        for (double a : values) {
            StringBuilder cells = new StringBuilder();
            for (double b : values) {
                cells.append(bit(double_lt(a, b))).append(bit(double_le(a, b))).append(bit(double_gt(a, b)))
                        .append(bit(double_ge(a, b))).append(bit(double_eq(a, b))).append(bit(double_ne(a, b)))
                        .append(bit(double_notLt(a, b))).append(bit(notFlag(double_lt(a, b))));
            }
            System.out.println("double " + cells);
        }
        for (int i = 0; i < values.length; i++) {
            double a = values[i], b = values[(i + 1) % values.length], c = values[(i + 2) % values.length];
            System.out.println("double comb " + bit(double_and(a, b, c)) + bit(double_or(a, b, c)) + bit(double_xor(a, b, c)));
        }
    }

    static void refs() {
        Box box = new Box(1);
        Object[] values = {null, box, new Box(1), new Other(), new Box[] {box}, new int[0]};
        for (Object a : values) {
            StringBuilder cells = new StringBuilder();
            for (Object b : values) {
                cells.append(bit(refEq(a, b))).append(bit(refNe(a, b)));
            }
            System.out.println("ref " + cells + " " + bit(isNull(a)) + bit(nonNull(a)) + bit(isShape(a))
                    + bit(isBox(a)) + bit(isBoxArray(a)) + bit(notIsShape(a)) + bit(notFlag(isShape(a))));
        }
        for (int i = 0; i < values.length; i++) {
            Object a = values[i], b = values[(i + 1) % values.length];
            System.out.println("ref comb " + bit(andRef(a, b)) + bit(orRef(a, b)) + bit(xorRef(a, b)));
        }
    }

    static void stored() {
        System.out.println("field " + bit(inFieldInt(1, 2)) + bit(inFieldDouble(Double.NaN, 2.0)) + bit(field));
        System.out.println("array " + bit(inArrayFloat(Float.NaN, 2.0f)) + bit(slots[0]) + bit(slots[1])
                + bit(inArrayLong(Long.MIN_VALUE, Long.MIN_VALUE)) + bit(slots[2]) + bit(slots[3]));
    }

    public static void main(String[] args) {
        System.out.println("extra " + bit(int_lt(0, 1)) + bit(double_lt(0.0, 1.0)));
        ints();
        longs();
        floats();
        doubles();
        refs();
        stored();
    }
}
