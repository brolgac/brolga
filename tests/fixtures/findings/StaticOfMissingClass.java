import java.lang.management.MemoryType;

/**
 * Reads a static field of a class the library lacks, inside a loop and twice in a row, so load
 * elimination sees a hoisting candidate and a repeated load.
 */
public class StaticOfMissingClass {
    public static void main(String[] args) {
        long sum = 0;
        for (int i = 0; i < 3; i++) {
            MemoryType unit = MemoryType.HEAP;
            MemoryType again = MemoryType.HEAP;
            if (args.length > 5) {
                sum += unit.ordinal() + again.ordinal();
            }
            sum += i;
        }
        System.out.println(sum);
    }
}
