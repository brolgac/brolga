// The runtime allocates the `ArithmeticException` an integer division by zero throws; no
// compiled `new` creates it.
public class UncountedRuntimeAllocation {
    public static void main(String[] args) {
        int divisor = args.length;
        try {
            System.out.println(10 / divisor);
        } catch (ArithmeticException e) {
            System.out.println("caught " + e.getMessage());
        }
    }
}
