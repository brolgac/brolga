/**
 * A shutdown hook joins "main", in a program that starts no thread. The mode is the first
 * argument:
 * - {@code signal}: main spins until a signal; the hook ends the loop, and the join returns once
 *   main ends;
 * - {@code exit}: main calls {@code System.exit}, which stops it for good;
 * - {@code return}: main returns, so the join returns at once, as on the JVM.
 */
public class HookJoinsMain {
    static volatile boolean running = true;
    static long spins;

    public static void main(String[] args) {
        Thread main = Thread.currentThread();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            running = false;
            try {
                main.join();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            System.out.println("hook joined main, alive " + main.isAlive());
        }, "hook"));
        System.out.println("ready");
        switch (args[0]) {
            case "signal" -> {
                while (running) {
                    spins++;
                }
            }
            case "exit" -> System.exit(3);
            case "return" -> System.out.println("main returns");
            default -> throw new IllegalArgumentException(args[0]);
        }
    }
}
