import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.LockSupport;

/**
 * {@code main} returns and every other thread waits for good, so nothing can run again except
 * through a signal. The JVM waits for the signal and runs the hooks at it. The mode is the first
 * argument:
 * - {@code park}: a thread parks for good, and a hook is registered;
 * - {@code pool}: a fixed pool that is never shut down idles, and a hook is registered;
 * - {@code bare}: as {@code park}, with no hook, so the deadlock report ends the program.
 */
public class WaitForSignal {
    public static void main(String[] args) throws Exception {
        String mode = args[0];
        if (!mode.equals("bare")) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook ran")));
        }
        System.out.println("ready");
        switch (mode) {
            case "park", "bare" -> {
                Thread parked = new Thread(() -> {
                    while (true) {
                        LockSupport.park();
                    }
                }, "parked");
                // A thread made by the launcher's virtual thread would be a daemon.
                parked.setDaemon(false);
                parked.start();
            }
            case "pool" -> {
                ExecutorService pool = Executors.newFixedThreadPool(1);
                pool.submit(() -> {}).get();
            }
            default -> throw new IllegalArgumentException(mode);
        }
    }
}
