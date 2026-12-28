import java.net.InetAddress;

/**
 * {@code isReachable} where nothing answers, which `stalled_echo.c` arranges: the time limit, the
 * threads that run meanwhile, interrupts, and an exit while a thread waits.
 */
public class InterfaceReachWaits {
    static void reach(int timeout) {
        long from = System.nanoTime();
        try {
            boolean answered = InetAddress.getByName("127.0.0.1").isReachable(timeout);
            long waited = (System.nanoTime() - from) / 1_000_000;
            System.out.println("reach " + timeout + " = " + answered + " " + (waited >= timeout)
                    + " " + Thread.currentThread().isInterrupted());
        } catch (Exception thrown) {
            System.out.println("reach ! " + thrown);
        }
    }

    public static void main(String[] args) throws Exception {
        reach(0);
        reach(300);
        for (var builder : new Thread.Builder[] {Thread.ofPlatform(), Thread.ofVirtual()}) {
            Thread waiter = builder.start(() -> reach(600));
            Thread.sleep(100);
            System.out.println("ran while it waited " + waiter.isAlive());
            waiter.join();

            // An interrupt ends neither wait, and stays set.
            builder.start(() -> {
                Thread.currentThread().interrupt();
                reach(300);
            }).join();
            Thread interrupted = builder.start(() -> reach(600));
            Thread.sleep(100);
            interrupted.interrupt();
            interrupted.join();
        }

        Runtime.getRuntime()
                .addShutdownHook(new Thread(() -> System.out.println("hook")));
        Thread.ofPlatform().daemon().start(() -> reach(600_000));
        Thread.sleep(100);
        System.exit(3);
    }
}
