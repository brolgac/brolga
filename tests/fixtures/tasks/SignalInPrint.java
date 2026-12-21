import java.util.Arrays;
import java.util.List;
import java.util.Vector;

/**
 * SIGTERM during a print or a library lock, with a hook that prints. The program prints "ready"
 * on standard error before the signal can come. The mode is the first argument:
 * - {@code write}: main prints a line longer than a pipe holds, so the print is under way, and
 *   waits for the reader, while the test sends the signal;
 * - {@code stuck}: as {@code write}, with a hook that prints on standard error, while the test
 *   never reads standard output;
 * - {@code tostring}, {@code print}: main prints an object whose {@code toString} loops, through
 *   {@code println(Object)} or {@code print(Object)}, which convert it before the print begins;
 * - {@code format}: as {@code tostring} through {@code printf}, whose formatter calls
 *   {@code toString} with the stream's lock held, as the JVM does;
 * - {@code vector}: a callback loops inside {@code Vector.removeIf}, which holds the lock the
 *   hook wants;
 * - {@code yields}, {@code polls}: a hook sorts a large array each turn and checks whether a
 *   writer resumed after the standard output pipe was drained. The former yields after sorting.
 * In these two modes the hook writes only to standard error. Otherwise it prints whether main
 * went on past the print, on standard output unless the mode is {@code stuck}. In modes that
 * signal hook entry it first prints "hook starts" on standard error, which no lock holds.
 * A thread start first makes this a program whose threads run as tasks.
 */
public class SignalInPrint {
    static volatile boolean after;
    static final Vector<Integer> VECTOR = new Vector<>(List.of(1, 2, 3));

    public static void main(String[] args) throws Exception {
        Thread first = new Thread(() -> {
        });
        first.start();
        first.join();
        String mode = args[0];
        int[] source = null;
        if (mode.equals("yields") || mode.equals("polls")) {
            source = new int[1 << 20];
            int value = 1;
            for (int i = 0; i < source.length; i++) {
                value = value * 1664525 + 1013904223;
                source[i] = value;
            }
        }
        int[] sortSource = source;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (mode.equals("yields") || mode.equals("polls")) {
                System.err.println("hook starts");
                for (int turn = 0; turn < 100; turn++) {
                    int[] copy = sortSource.clone();
                    Arrays.sort(copy);
                    if (mode.equals("yields")) {
                        Thread.yield();
                    }
                    if (after) {
                        System.err.println("saw");
                        return;
                    }
                }
                System.err.println("gave up");
            } else if (mode.equals("write") || mode.equals("format") || mode.equals("vector")) {
                System.err.println("hook starts");
            }
            if (mode.equals("yields") || mode.equals("polls")) {
                return;
            } else if (mode.equals("vector")) {
                System.out.println("hook " + VECTOR.size());
            } else if (mode.equals("stuck")) {
                System.err.println("hook " + after);
            } else {
                System.out.println("hook " + after);
            }
        }, "hook"));
        Object looping = new Object() {
            @Override
            public String toString() {
                System.err.println("ready");
                for (;;) {
                }
            }
        };
        switch (mode) {
            case "write", "stuck", "yields", "polls" -> {
                System.err.println("ready");
                System.out.println("x".repeat(mode.equals("yields") || mode.equals("polls") ? 1 << 18 : 1 << 20));
                after = true;
                for (;;) {
                }
            }
            case "tostring" -> System.out.println(looping);
            case "print" -> System.out.print(looping);
            case "format" -> System.out.printf("%s%n", looping);
            case "vector" -> VECTOR.removeIf(x -> {
                System.err.println("ready");
                for (;;) {
                }
            });
            default -> throw new IllegalArgumentException(mode);
        }
        after = true;
    }
}
