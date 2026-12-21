// One hook joins another while that one is still running, in a program that starts no thread.
public class HookJoinsHook {
    static volatile boolean entered;
    static Thread second;

    // A missed wait ends the program before either hook can report success.
    static void await(java.util.function.BooleanSupplier met, String missed) {
        long end = System.nanoTime() + 10_000_000_000L;
        while (!met.getAsBoolean()) {
            if (System.nanoTime() > end) {
                System.out.println(missed);
                Runtime.getRuntime().halt(3);
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }
    }

    public static void main(String[] args) {
        Thread first = new Thread(() -> {
            entered = true;
            await(() -> second.getState() == Thread.State.WAITING, "the second hook never waited");
            System.out.println("first hook done");
        });
        second = new Thread(() -> {
            await(() -> entered, "the first hook never started");
            try {
                first.join();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            System.out.println("second hook ran after the join");
        });
        Runtime.getRuntime().addShutdownHook(first);
        Runtime.getRuntime().addShutdownHook(second);
    }
}
