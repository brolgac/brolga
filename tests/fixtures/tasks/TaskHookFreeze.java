/**
 * Tasks that are ready when the shutdown begins try to remove hook H and add hook H2. The mode
 * says how {@code main} ends: {@code exit} or {@code natural}. Once the shutdown has begun,
 * {@code Runtime} refuses both changes. The tasks wait until H runs, which shows that it has
 * begun, and H waits for them, so the process cannot end before they have tried.
 */
public class TaskHookFreeze {
    static volatile boolean begun;

    public static void main(String[] args) {
        String mode = args[0];
        Thread[] changes = new Thread[2];
        Thread h = new Thread(() -> {
            begun = true;
            for (Thread change : changes) {
                join(change);
            }
            System.out.println("H ran");
        });
        Thread h2 = new Thread(() -> System.out.println("H2 ran"));
        Runtime.getRuntime().addShutdownHook(h);
        changes[0] = Thread.ofVirtual().start(() -> System.out.println("remove H: " + attempt(() -> {
            return Runtime.getRuntime().removeShutdownHook(h);
        })));
        changes[1] = Thread.ofVirtual().start(() -> System.out.println("add H2: " + attempt(() -> {
            Runtime.getRuntime().addShutdownHook(h2);
            return true;
        })));
        if (mode.equals("exit")) {
            System.exit(23);
        }
    }

    interface Change {
        boolean run();
    }

    /** Makes the change once the shutdown has begun, and says how it went. */
    static String attempt(Change change) {
        while (!begun) {
            Tasks.yieldNow();
        }
        try {
            return "returned " + change.run();
        } catch (IllegalStateException e) {
            return "IllegalStateException";
        }
    }

    static void join(Thread thread) {
        try {
            thread.join();
        } catch (InterruptedException e) {
            throw new AssertionError("nothing interrupts the hook", e);
        }
    }
}
