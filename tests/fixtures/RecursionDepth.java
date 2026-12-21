/** Recurses until the stack runs out and says whether it got past a depth. */
public class RecursionDepth {
    static int depth;

    public static void main(String[] args) {
        try {
            descend(1);
        } catch (StackOverflowError e) {
            System.out.println(depth > 50000 ? "deep" : "shallow");
        }
    }

    static int descend(int n) {
        depth = n;
        return descend(n + 1) + 1;
    }
}
