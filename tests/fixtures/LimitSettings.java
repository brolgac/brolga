// Prints whether an 8 MB array fits in the heap and whether a 20000-deep recursion fits on the
// stack. The test runs it under limits far from both sizes, so only the settings decide.
public class LimitSettings {
    static int depth(int n) {
        return n == 0 ? 0 : depth(n - 1) + 1;
    }

    public static void main(String[] args) {
        try {
            System.out.println("array " + new byte[8 << 20].length);
        } catch (OutOfMemoryError e) {
            System.out.println("array " + e);
        }
        try {
            System.out.println("depth " + depth(20000));
        } catch (StackOverflowError e) {
            System.out.println("depth " + e);
        }
    }
}
