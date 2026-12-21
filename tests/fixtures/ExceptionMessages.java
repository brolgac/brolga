// Messages of the exceptions the runtime builds are fresh strings, as on the JVM: never the
// same object as an equal literal or an earlier message. A loop of distinct messages keeps none
// of them alive, so it finishes under a small maximum heap.
public class ExceptionMessages {
    static int zero;

    static String aioobe(int index) {
        try {
            int[] a = new int[3];
            return "" + a[index];
        } catch (ArrayIndexOutOfBoundsException e) {
            return e.getMessage();
        }
    }

    public static void main(String[] args) {
        String index = aioobe(5);
        System.out.println(index + ": literal " + (index == "Index 5 out of bounds for length 3")
            + ", twice " + (index == aioobe(5))
            + ", interned " + (index.intern() == "Index 5 out of bounds for length 3"));
        String divide = null;
        try {
            System.out.println(1 / zero);
        } catch (ArithmeticException e) {
            divide = e.getMessage();
        }
        System.out.println(divide + ": literal " + (divide == "/ by zero"));
        String negative = null;
        try {
            System.out.println(new int[zero - 1].length);
        } catch (NegativeArraySizeException e) {
            negative = e.getMessage();
        }
        System.out.println(negative + ": literal " + (negative == "-1"));

        // Each throw builds its message whether or not it is read. The loop does not read them,
        // because the JVM drops the message of an implicit exception thrown often enough.
        int[] three = new int[3];
        int caught = 0;
        for (int i = 3; i < 200_003; i++) {
            try {
                three[i] = 1;
            } catch (ArrayIndexOutOfBoundsException e) {
                caught++;
            }
        }
        System.out.println("distinct messages " + caught);
    }
}
