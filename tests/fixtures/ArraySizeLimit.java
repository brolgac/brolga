import java.util.Arrays;
import java.util.function.IntFunction;

// Arrays at and just under the longest length the JVM allocates. The longest two lengths
// are refused for their size, and the next ones fail for lack of heap, as the program's
// maximum heap is small.
public class ArraySizeLimit {
    static void attempt(String name, IntFunction<Object> make) {
        for (int past = 0; past <= 4; past++) {
            try {
                make.apply(Integer.MAX_VALUE - past);
                System.out.println(name + " " + past + " allocated");
            } catch (OutOfMemoryError e) {
                System.out.println(name + " " + past + " " + e.getMessage());
            }
        }
    }

    public static void main(String[] args) {
        attempt("boolean", n -> new boolean[n]);
        attempt("byte", n -> new byte[n]);
        attempt("char", n -> new char[n]);
        attempt("short", n -> new short[n]);
        attempt("int", n -> new int[n]);
        attempt("long", n -> new long[n]);
        attempt("float", n -> new float[n]);
        attempt("double", n -> new double[n]);
        attempt("Object", n -> new Object[n]);
        attempt("String", n -> new String[n]);
        attempt("int[]", n -> new int[n][]);
        attempt("rows", n -> new int[n][2]);
        attempt("columns", n -> new int[2][n]);
        attempt("copyOf", n -> Arrays.copyOf(new int[1], n));
        try {
            Object ignored = new int[Integer.MAX_VALUE][Integer.MAX_VALUE];
        } catch (OutOfMemoryError e) {
            System.out.println("both " + e.getMessage());
        }
        try {
            Object ignored = new int[0][Integer.MAX_VALUE];
            System.out.println("no rows allocated");
        } catch (OutOfMemoryError e) {
            System.out.println("no rows " + e.getMessage());
        }
        try {
            Object ignored = new int[-1][Integer.MAX_VALUE];
        } catch (NegativeArraySizeException e) {
            System.out.println("negative " + e.getMessage());
        }
        // The program carries on after each error.
        int[] fine = new int[1000];
        System.out.println(fine.length);
    }
}
