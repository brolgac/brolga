/**
 * A task's exception is dropped without a word when printing it throws, as the JVM drops what a
 * virtual thread's handler throws.
 */
public class TaskErrNull {
    public static void main(String[] args) {
        System.setErr(null);
        Tasks.start(() -> {
            throw new IllegalStateException("not printed");
        });
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
        System.out.println("main done");
    }
}
