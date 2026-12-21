/**
 * A program that starts no thread sets the default handler, and a StackOverflowError escapes
 * main. The handler runs at the top of the stack, and the status is 1.
 */
public class MainDefaultHandler {
    static int depth(int n) {
        return depth(n + 1) + 1;
    }

    public static void main(String[] args) {
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> System.out.println("default handler: "
                + t.getName() + " " + e.getClass().getName() + " alive " + t.isAlive()));
        System.out.println(depth(0));
    }
}
