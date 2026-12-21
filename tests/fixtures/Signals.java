import java.io.IOException;
import java.util.stream.Stream;

/**
 * Programs a signal stops. `MODE` picks what the program is doing when it arrives. Each prints
 * `ready` once the signal may be sent, and the test sends it then.
 */
public class Signals {
    static long work;
    static boolean forever = true;

    public static void main(String[] args) throws IOException {
        String mode = System.getenv("MODE");
        // Without this, the handler ends the process itself.
        if (!mode.startsWith("unhooked")) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> hook(mode)));
        }
        switch (mode) {
            case "loop", "unhookedLoop", "hookThrows" -> {
                ready();
                while (forever) {
                    work++;
                }
            }
            case "recursion" -> {
                ready();
                work = fib(90);
            }
            case "mutualRecursion" -> {
                ready();
                work = left(90);
            }
            case "allocating" -> {
                ready();
                Object[] kept = new Object[64];
                for (int i = 0; forever; i++) {
                    kept[i & 63] = new int[1000];
                }
            }
            case "stream" -> {
                ready();
                Stream.iterate(0, i -> i + 1).forEach(i -> work += i);
            }
            case "catching" -> {
                ready();
                while (forever) {
                    try {
                        Object nothing = null;
                        nothing.hashCode();
                    } catch (NullPointerException e) {
                        work++;
                    }
                }
            }
            case "reading", "unhookedReading" -> {
                ready();
                System.in.read();
                System.out.println("read returned");
            }
            // Far longer than the test waits, so only the signal can end it.
            case "sleeping", "unhookedSleeping" -> {
                ready();
                try {
                    Thread.sleep(600_000);
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
                System.out.println("woke");
            }
            case "writing" -> {
                ready();
                byte[] block = new byte[1 << 16];
                while (forever) {
                    System.out.write(block, 0, block.length);
                }
            }
            // Far more than a pipe holds, in pieces on both sides of what one write takes.
            case "output" -> {
                byte[] block = new byte[1 << 20];
                for (int i = 0; i < block.length; i++) {
                    block[i] = (byte) ('a' + i % 23);
                }
                int[] lengths = {1, 100, 4095, 4096, 4097, 65536, 70000, block.length - 3};
                for (int from = 0; from < 3; from++) {
                    for (int length : lengths) {
                        System.out.write(block, from, length);
                        System.out.println(" " + length);
                    }
                }
            }
            case "removed" -> {
                Thread removed = new Thread(() -> System.out.println("removed hook ran"));
                Runtime.getRuntime().addShutdownHook(removed);
                Runtime.getRuntime().removeShutdownHook(removed);
                ready();
                while (forever) {
                    work++;
                }
            }
            case "initializer" -> System.out.println(Spinning.VALUE);
            case "printed", "unhookedPrinted" -> {
                System.out.println("a line");
                System.out.print("half a line");
                System.out.printf(" and %d", 42);
                // These stay in `System.out`'s buffer, and a signal loses them.
                System.out.write('l');
                System.out.write('s');
                System.err.println("printed");
                ready();
                while (forever) {
                    work++;
                }
            }
            // The signal arrives while a hook runs, whatever began the shutdown.
            case "duringSignalHooks" -> {
                ready();
                while (forever) {
                    work++;
                }
            }
            case "duringExitHooks" -> System.exit(7);
            case "duringReturnHooks" -> {
            }
            case "exitInHook" -> System.exit(7);
            case "ignored" -> {
                ready();
                System.out.println("read " + System.in.read());
            }
            default -> throw new AssertionError("unknown mode");
        }
    }

    static void ready() {
        System.out.println("ready");
        System.out.flush();
    }

    static void hook(String mode) {
        switch (mode) {
            case "duringSignalHooks", "duringExitHooks", "duringReturnHooks" -> {
                System.out.println("in hook");
                System.out.flush();
                try {
                    System.out.println("hook read " + System.in.read());
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
            }
            case "exitInHook" -> {
                System.out.println("in hook");
                System.exit(5);
                System.out.println("exit returned");
            }
            case "hookThrows" -> throw new UnsupportedOperationException("the hook failed");
            case "allocating", "stream" -> {
                StringBuilder text = new StringBuilder();
                for (int i = 0; i < 2000; i++) {
                    text.append(Integer.toString(i));
                }
                System.out.println("hook built " + text.length());
            }
            case "ignored" -> System.out.println("hook at exit");
            // Standard output is full when the signal arrives.
            case "writing" -> System.err.println("hook");
            default -> System.out.println("hook");
        }
    }

    static long fib(int n) {
        return n < 2 ? n : fib(n - 1) + fib(n - 2);
    }

    static long left(int n) {
        return n < 2 ? n : right(n - 1) + right(n - 2);
    }

    static long right(int n) {
        return n < 2 ? n : left(n - 1) + left(n - 2);
    }

    static class Spinning {
        static final int VALUE;

        static {
            ready();
            while (forever) {
                work++;
            }
            VALUE = 1;
        }
    }
}
