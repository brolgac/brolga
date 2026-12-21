import java.util.Arrays;

/**
 * How a program with tasks ends, chosen by the first argument. On the JVM, whatever runs after an
 * exit begins runs beside the hook threads, so every task but the one that ends the program
 * yields without printing. Every endless loop gives up after 20 seconds.
 */
public class TaskEnd {
    static int[][] held;
    static String mode;
    static int depth;

    /** When the program has not ended by then, it stops with status 99, so no run spins for good. */
    static final long DEADLINE = System.nanoTime() + 20_000_000_000L;

    /** Yields once, and stops the program if it is past {@link #DEADLINE}. */
    static void yieldBounded() {
        Tasks.yieldNow();
        if (System.nanoTime() > DEADLINE) {
            System.out.println("no end");
            Runtime.getRuntime().halt(99);
        }
    }

    public static void main(String[] args) {
        mode = args[0];
        if (mode.endsWith("-hook")) {
            Runtime.getRuntime().addShutdownHook(new Thread(TaskEnd::hook));
        }
        Tasks.start(TaskEnd::idle);
        switch (mode) {
            case "exit", "exit-hook" -> Tasks.start(() -> end(false, 23));
            case "exit-deep", "exit-deep-hook", "exit-deep-overflow-hook" ->
                Tasks.start(() -> deep(4000, false, 24));
            case "halt", "halt-hook" -> Tasks.start(() -> end(true, 25));
            case "halt-deep-hook" -> Tasks.start(() -> deep(4000, true, 26));
            case "main-deep-exit-hook", "main-deep-halt-hook" -> {
                Tasks.start(() -> {
                    collect();
                    end(TaskEnd.mode.contains("halt"), 28);
                });
                // Deeper than this, the JVM's own yield sometimes overflows the virtual thread.
                parkDeep(1000);
            }
            case "main-exit-hook" -> {
                System.out.println("main exits");
                System.exit(29);
            }
            case "main-halt-hook" -> {
                System.out.println("main halts");
                Runtime.getRuntime().halt(30);
            }
            case "main-returns", "main-returns-hook" -> System.out.println("main returns");
            case "main-throws-hook" -> throw new IllegalStateException("main failed");
            default -> throw new IllegalArgumentException(mode);
        }
        if (mode.startsWith("main-")) {
            return;
        }
        while (true) {
            yieldBounded();
        }
    }

    /** Yields for good without printing. */
    static void idle() {
        while (true) {
            yieldBounded();
        }
    }

    static void end(boolean halt, int status) {
        System.out.println(halt ? "halting " + status : "exiting " + status);
        if (halt) {
            Runtime.getRuntime().halt(status);
        }
        System.exit(status);
    }

    static void deep(int frames, boolean halt, int status) {
        if (frames == 0) {
            end(halt, status);
        }
        deep(frames - 1, halt, status);
    }

    /**
     * Holds an array in each of `frames` frames on `main`'s own stack, then yields for good at the
     * bottom. Prints only if a collection lost one.
     */
    static void parkDeep(int frames) {
        int[] mine = new int[16];
        Arrays.fill(mine, frames + 1);
        if (frames == 0) {
            while (true) {
                yieldBounded();
                if (mine[0] != 1) {
                    System.out.println("lost");
                }
            }
        }
        parkDeep(frames - 1);
        if (mine[15] != frames + 1) {
            System.out.println("lost");
        }
    }

    /** Fills the heap and collects, so a slot lost from a parked stack would be reused. */
    static void collect() {
        for (int round = 0; round < 3; round++) {
            held = new int[500][];
            for (int i = 0; i < held.length; i++) {
                held[i] = new int[16];
            }
            System.gc();
            Tasks.yieldNow();
        }
    }

    static void hook() {
        collect();
        if (mode.contains("overflow")) {
            System.out.println("hook overflow " + overflows());
        }
        System.out.println("hook ran");
    }

    /** Recurses until the stack overflows and reports that it did. */
    static boolean overflows() {
        try {
            recurse(0);
            return false;
        } catch (StackOverflowError e) {
            return true;
        }
    }

    static void recurse(int n) {
        depth = n;
        recurse(n + 1);
    }
}
