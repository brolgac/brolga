/**
 * SIGTERM with a hook registered. A worker prints "ready", and the test then sends the signal.
 * The mode is the first argument:
 * - {@code loop}: the worker spins without yielding, and main is ready, having yielded once;
 * - {@code main-deep}: as {@code loop}, with main's yield 1,000 frames deep;
 * - {@code idle}: the worker sleeps and main joins it, so the signal arrives while every thread
 *   waits;
 * - {@code overflow}: the worker overflows its stack again and again, so the signal often arrives
 *   while the runtime makes a {@code StackOverflowError}.
 * The hook allocates, so a stress build collects with every other stack suspended.
 */
public class ThreadSignals {
    static final long PATIENCE = 20_000_000_000L;
    static int[][] held;
    static long overflows;

    public static void main(String[] args) throws Exception {
        Runtime.getRuntime().addShutdownHook(new Thread(ThreadSignals::hook, "hook"));
        String mode = args[0];
        Thread worker = new Thread(() -> work(mode), "worker");
        worker.start();
        switch (mode) {
            case "loop" -> Thread.yield();
            case "main-deep" -> deep(1000);
            case "idle", "overflow" -> worker.join();
            default -> throw new IllegalArgumentException(mode);
        }
        System.out.println("main resumed");
    }

    static void work(String mode) {
        System.out.println("ready");
        // Counted from here, because main's frames take most of the time in a slow build.
        long start = System.nanoTime();
        long n = 0;
        switch (mode) {
            case "idle" -> {
                try {
                    Thread.sleep(20_000);
                } catch (InterruptedException e) {
                    System.out.println("interrupted");
                }
            }
            case "overflow" -> {
                while (System.nanoTime() - start < PATIENCE) {
                    try {
                        recurse(0);
                    } catch (StackOverflowError e) {
                        overflows++;
                    }
                }
            }
            default -> {
                while (System.nanoTime() - start < PATIENCE) {
                    n++;
                }
            }
        }
        System.out.println("no signal " + n);
        Runtime.getRuntime().halt(99);
    }

    static long recurse(long n) {
        return recurse(n + 1) + 1;
    }

    static void deep(int n) {
        int[] mine = new int[] {n};
        if (n > 0) {
            deep(n - 1);
        } else {
            Thread.yield();
        }
        if (mine[0] != n) {
            System.out.println("corrupt " + n);
        }
    }

    static void hook() {
        held = new int[2000][];
        for (int i = 0; i < held.length; i++) {
            held[i] = new int[] {i};
        }
        long sum = 0;
        for (int[] a : held) {
            sum += a[0];
        }
        System.out.println("hook ran " + sum);
    }
}
