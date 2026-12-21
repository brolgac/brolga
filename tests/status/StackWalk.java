/** Missing: {@code StackWalker}. */
public class StackWalk {
    public static void main(String[] args) {
        long count = StackWalker.getInstance().walk(stream -> stream.count());
        System.out.println(count);
    }
}
