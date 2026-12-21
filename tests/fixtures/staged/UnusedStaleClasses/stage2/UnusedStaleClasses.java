import java.util.function.Function;
import java.util.function.IntFunction;

public class UnusedStaleClasses {
    public static void main(String[] args) {
        Base base = new Base() {};
        System.out.println(base.name());
        System.out.println(new Face().name());
        primitiveArrays();
    }

    static void primitiveArrays() {
        Class<?>[] literals = {
            boolean[].class, byte[].class, char[].class, short[].class,
            int[].class, long[].class, float[].class, double[].class,
        };
        for (Class<?> literal : literals) {
            System.out.println(literal.getName());
        }
        Object[] arrays = {
            new boolean[1], new byte[2], new char[3], new short[4],
            new int[5], new long[6], new float[7], new double[8],
        };
        for (Object array : arrays) {
            System.out.println(describe(array));
        }
        System.out.println(((boolean[]) arrays[0]).length + ((byte[]) arrays[1]).length
                + ((char[]) arrays[2]).length + ((short[]) arrays[3]).length
                + ((int[]) arrays[4]).length + ((long[]) arrays[5]).length
                + ((float[]) arrays[6]).length + ((double[]) arrays[7]).length);
        System.out.println(((char[]) arrays[2]).clone().length);

        int[][][] cube = new int[2][3][4];
        System.out.println(cube.getClass().getName() + " " + cube[1][2].length);
        byte[][] rows = new byte[2][];
        System.out.println(rows.getClass().getName() + " " + (rows[0] == null));
        Object grid = new long[1][1];
        System.out.println((grid instanceof long[][]) + " " + (grid instanceof double[][]));
        System.out.println(((long[][]) grid)[0].length);
        System.out.println(boolean[][].class.getName() + " " + short[][][].class.getName());

        IntFunction<double[]> make = double[]::new;
        System.out.println(make.apply(3).length);
        Function<float[][], Object> copy = float[][]::clone;
        System.out.println(copy.apply(new float[4][1]).getClass().getName());
    }

    static String describe(Object array) {
        return switch (array) {
            case boolean[] a -> "boolean " + a.length;
            case byte[] a -> "byte " + a.length;
            case char[] a -> "char " + a.length;
            case short[] a -> "short " + a.length;
            case int[] a -> "int " + a.length;
            case long[] a -> "long " + a.length;
            case float[] a -> "float " + a.length;
            case double[] a -> "double " + a.length;
            default -> "other";
        };
    }
}
