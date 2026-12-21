/**
 * Uncontended and recursive {@code synchronized} blocks in a program that starts no task, so its
 * monitors are null checks. The arguments are the mode, {@code lock} or {@code recursive}, and the
 * number of iterations. It prints a checksum. {@code BenchMonitors} runs the same loops in a
 * program that can start tasks.
 */
public class BenchLocks {
    static final Object[] locks = {new Object(), new Object()};
    static long counter;

    static void lock(Object o, int n) {
        for (int i = 0; i < n; i++) {
            synchronized (o) {
                counter += i;
            }
        }
    }

    static void recursive(Object o, int n) {
        for (int i = 0; i < n; i++) {
            synchronized (o) {
                synchronized (o) {
                    counter += i;
                }
            }
        }
    }

    public static void main(String[] args) {
        int n = Integer.parseInt(args[1]);
        Object o = locks[args.length % 2];
        switch (args[0]) {
            case "lock" -> lock(o, n);
            case "recursive" -> recursive(o, n);
            default -> throw new IllegalArgumentException(args[0]);
        }
        System.out.println(counter);
    }
}
