import java.util.Arrays;

/** Uses Arrays and the function interfaces, but not parallelPrefix. */
public class ArraysWithoutParallelPrefix {
    public static void main(String[] args) {
        int[] values = {3, 1, 2};
        Arrays.sort(values);
        Arrays.setAll(values, i -> values[i] * 2);
        System.out.println(Arrays.toString(values));
    }
}
