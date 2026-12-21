import java.io.Console;

/**
 * Hooks at the terminal. A prompted read keeps every other prompt, read and print waiting until
 * its line ends, as {@code Console} documents. The mode comes from {@code MODE}. What each read
 * returned is printed once no read is left, so the order on the screen is fixed.
 */
public class ConsoleShutdown {
    static final Console CONSOLE = System.console();
    static volatile boolean firstReads;
    static volatile String first;

    static Thread hook(Runnable body) {
        Thread hook = new Thread(body);
        Runtime.getRuntime().addShutdownHook(hook);
        return hook;
    }

    static String password(String prompt) {
        return new String(CONSOLE.readPassword(prompt));
    }

    static void awaitFirst() {
        while (first == null) {
            Thread.yield();
        }
    }

    static void idle() {
        while (true) {
            Thread.yield();
        }
    }

    public static void main(String[] args) {
        if (CONSOLE == null) {
            System.out.println("no console");
            return;
        }
        switch (System.getenv("MODE")) {
            // Two hooks ask for a password at once.
            case "twoHooks" -> {
                hook(() -> {
                    firstReads = true;
                    first = password("first? ");
                });
                hook(() -> {
                    while (!firstReads) {
                        Thread.yield();
                    }
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                    String second = password("second? ");
                    awaitFirst();
                    System.out.println(first + " " + second);
                });
                System.out.println("ready? ");
                idle();
            }
            // The signal comes while main reads a password, and a hook asks for another.
            case "mainThenHook" -> {
                hook(() -> {
                    String second = password("second? ");
                    awaitFirst();
                    System.out.println(first + " " + second);
                });
                first = password("first? ");
                idle();
            }
            // The hook waits for the password main reads.
            case "hookAwaits" -> {
                hook(() -> {
                    awaitFirst();
                    System.out.println("hook " + first);
                });
                first = password("first? ");
                idle();
            }
            // The hook prints while main reads a line.
            case "hookPrints" -> {
                hook(() -> {
                    CONSOLE.printf("printed%n");
                    awaitFirst();
                    System.out.println("hook " + first);
                });
                first = CONSOLE.readLine("first? ");
                idle();
            }
            default -> throw new AssertionError(System.getenv("MODE"));
        }
    }
}
