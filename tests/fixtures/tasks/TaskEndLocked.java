/** A task calls {@code exit} while it holds a lock, and a hook runs. */
public class TaskEndLocked {
    static final Object lock = new Object();

    public static void main(String[] args) {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook ran")));
        Tasks.start(() -> {
            synchronized (lock) {
                System.out.println("exiting 27");
                System.exit(27);
            }
        });
        long deadline = System.nanoTime() + 20_000_000_000L;
        while (System.nanoTime() < deadline) {
            Tasks.yieldNow();
        }
        System.out.println("no end");
        Runtime.getRuntime().halt(99);
    }
}
