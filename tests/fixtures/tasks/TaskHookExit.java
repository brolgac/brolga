/** A second exit stops just its caller. The remaining hook can still halt the process. */
public class TaskHookExit {
    public static void main(String[] args) {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            Tasks.start(TaskHookExit::fallback);
            if (args.length != 0) {
                deep();
            }
            System.exit(25);
        }));
        Runtime.getRuntime().addShutdownHook(new Thread(TaskHookExit::finish));
        System.exit(23);
    }

    static void deep() {
        try {
            deep();
        } catch (StackOverflowError exhausted) {
            System.exit(25);
        }
    }

    static void finish() {
        System.gc();
        Runtime.getRuntime().halt(27);
    }

    static void fallback() {
        long deadline = System.nanoTime() + 2_000_000_000L;
        while (System.nanoTime() < deadline) {
            Tasks.yieldNow();
        }
        Runtime.getRuntime().halt(99);
    }
}
