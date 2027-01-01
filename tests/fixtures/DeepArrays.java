import java.util.Arrays;
import java.util.List;
import java.util.Objects;

// Objects.deepEquals and Arrays.deepEquals, deepHashCode and deepToString over every kind of array.
public class DeepArrays {
    static final String[] KINDS = {
        "boolean", "byte", "short", "char", "int", "long", "float", "double", "Object"
    };

    static final String[] SHAPES = {"empty", "one", "other", "longer"};

    // No array, and equal to anything, arrays included.
    static final class Yes {
        @Override
        public boolean equals(Object other) {
            return true;
        }

        @Override
        public int hashCode() {
            return 0;
        }
    }

    // A new array on each call, so that equal contents never mean the same array.
    static Object make(int kind, int shape) {
        int length = shape == 0 ? 0 : shape == 3 ? 2 : 1;
        int value = shape == 2 ? 0 : 1;
        Object array = switch (kind) {
            case 0 -> new boolean[length];
            case 1 -> new byte[length];
            case 2 -> new short[length];
            case 3 -> new char[length];
            case 4 -> new int[length];
            case 5 -> new long[length];
            case 6 -> new float[length];
            case 7 -> new double[length];
            default -> new Object[length];
        };
        for (int i = 0; i < length; i++) {
            switch (array) {
                case boolean[] a -> a[i] = value == 1;
                case byte[] a -> a[i] = (byte) value;
                case short[] a -> a[i] = (short) value;
                case char[] a -> a[i] = (char) ('a' + value);
                case int[] a -> a[i] = value;
                case long[] a -> a[i] = value;
                case float[] a -> a[i] = value;
                case double[] a -> a[i] = value;
                default -> ((Object[]) array)[i] = "v" + value;
            }
        }
        return array;
    }

    // Arrays of each primitive type two and three levels deep, typed as such.
    static Object[][] typed() {
        return new Object[][] {
            {new boolean[][] {{true}}, new boolean[][][] {{{true}}}},
            {new byte[][] {{1}}, new byte[][][] {{{1}}}},
            {new short[][] {{1}}, new short[][][] {{{1}}}},
            {new char[][] {{'b'}}, new char[][][] {{{'b'}}}},
            {new int[][] {{1}}, new int[][][] {{{1}}}},
            {new long[][] {{1}}, new long[][][] {{{1}}}},
            {new float[][] {{1}}, new float[][][] {{{1}}}},
            {new double[][] {{1}}, new double[][][] {{{1}}}},
            {new String[][] {{"v1"}}, new String[][][] {{{"v1"}}}},
        };
    }

    static Object nest(Object value, int levels) {
        for (int i = 0; i < levels; i++) {
            value = new Object[] {value};
        }
        return value;
    }

    // Objects.deepEquals, then Arrays.deepEquals with the two as elements.
    static String equal(Object a, Object b) {
        return Objects.deepEquals(a, b) + " "
            + Arrays.deepEquals(new Object[] {a}, new Object[] {b});
    }

    static String show(Object a) {
        Object[] wrapped = {a};
        return Arrays.deepHashCode(wrapped) + " " + Arrays.deepToString(wrapped);
    }

    public static void main(String[] args) {
        for (int kind = 0; kind < KINDS.length; kind++) {
            for (int shape = 0; shape < SHAPES.length; shape++) {
                Object a = make(kind, shape);
                System.out.println(KINDS[kind] + " " + SHAPES[shape] + ": same " + equal(a, a)
                    + ", " + show(a));
                for (int other = 0; other < SHAPES.length; other++) {
                    System.out.println(KINDS[kind] + " " + SHAPES[shape] + " / " + SHAPES[other]
                        + ": " + equal(a, make(kind, other)));
                }
            }
        }

        // Every kind against every other, against what is no array, and against null.
        Object[] others = {"v1", 1, List.of(1), new Yes(), null};
        String[] otherNames = {"String", "Integer", "List", "Yes", "null"};
        for (int shape = 0; shape < 2; shape++) {
            for (int kind = 0; kind < KINDS.length; kind++) {
                Object a = make(kind, shape);
                for (int other = 0; other < KINDS.length; other++) {
                    if (other != kind) {
                        System.out.println(SHAPES[shape] + " " + KINDS[kind] + " / " + KINDS[other]
                            + ": " + equal(a, make(other, shape)));
                    }
                }
                for (int other = 0; other < others.length; other++) {
                    System.out.println(SHAPES[shape] + " " + KINDS[kind] + " / " + otherNames[other]
                        + ": " + equal(a, others[other]) + " " + equal(others[other], a));
                }
            }
        }
        System.out.println("null / null: " + equal(null, null));
        System.out.println("null arrays: " + Arrays.deepEquals(null, null) + " "
            + Arrays.deepEquals(null, new Object[0]) + " " + Arrays.deepEquals(new Object[0], null)
            + " " + Arrays.deepHashCode(null) + " " + Arrays.deepToString(null));
        System.out.println("null element: " + equal(nest(null, 1), nest(null, 1)) + " "
            + equal(nest(null, 1), nest("v1", 1)) + " " + equal(nest("v1", 1), nest(null, 1))
            + " " + show(null));

        for (int kind = 0; kind < KINDS.length; kind++) {
            for (int levels = 1; levels <= 2; levels++) {
                Object a = nest(make(kind, 1), levels);
                System.out.println(KINDS[kind] + " in " + levels + ": "
                    + equal(a, nest(make(kind, 1), levels)) + ", "
                    + equal(a, nest(make(kind, 2), levels)) + ", "
                    + equal(a, nest(make(kind, 3), levels)) + ", " + show(a));
            }
        }
        Object[][] first = typed();
        Object[][] second = typed();
        for (int kind = 0; kind < KINDS.length; kind++) {
            for (int depth = 0; depth < 2; depth++) {
                System.out.println(KINDS[kind] + " typed " + (depth + 2) + ": "
                    + equal(first[kind][depth], second[kind][depth]) + " " + show(first[kind][depth]));
            }
        }

        // NaN with two bit patterns, and the two zeros: as array content and as boxed elements.
        float[] floats = {Float.NaN, Float.intBitsToFloat(0x7fc00001), 0.0f, -0.0f};
        double[] doubles = {Double.NaN, Double.longBitsToDouble(0x7ff8000000000001L), 0.0, -0.0};
        for (int i = 0; i < floats.length; i++) {
            for (int j = 0; j < floats.length; j++) {
                System.out.println("float " + i + " / " + j + ": "
                    + equal(new float[] {floats[i]}, new float[] {floats[j]}) + " "
                    + equal(floats[i], floats[j]));
                System.out.println("double " + i + " / " + j + ": "
                    + equal(new double[] {doubles[i]}, new double[] {doubles[j]}) + " "
                    + equal(doubles[i], doubles[j]));
            }
            System.out.println("float, double " + i + ": " + show(new float[] {floats[i]}) + " "
                + show(new double[] {doubles[i]}));
        }

        // Only deepToString is defined for an array that contains itself.
        Object[] self = new Object[1];
        self[0] = self;
        Object[] outer = new Object[2];
        Object[] inner = {outer};
        outer[0] = inner;
        outer[1] = new long[] {1};
        long[] shared = {1};
        System.out.println(Arrays.deepToString(self));
        System.out.println(Arrays.deepToString(outer));
        System.out.println(Arrays.deepToString(new Object[] {shared, shared}));
    }
}
