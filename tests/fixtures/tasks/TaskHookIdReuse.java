import java.util.concurrent.locks.LockSupport;

/**
 * A hook is registered and main ends first. The last thread that is not a daemon starts a daemon,
 * which takes main's task id, and ends. The hooks' task then takes the ended thread's id, so the
 * ending thread switches to a new task under its own id.
 */
public class TaskHookIdReuse {
    public static void main(String[] args) {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> System.out.println("hook")));
        Thread worker = new Thread(() -> {
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                System.out.println("interrupted");
            }
            Thread daemon = new Thread(() -> {
                for (;;) {
                    LockSupport.park();
                }
            });
            daemon.setDaemon(true);
            daemon.start();
            System.out.println("worker ends");
        });
        // A thread inherits its creator's daemon status, and the test's JVM launcher runs main on
        // a virtual thread, which is always a daemon.
        worker.setDaemon(false);
        worker.start();
    }
}
