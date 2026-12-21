/**
 * A shutdown hook joins "main" after a signal, in a program that starts a thread. Main starts and
 * joins a thread, prints "ready", and spins until the hook ends its loop.
 */
public class HookJoinsMainThreads {
    static volatile boolean running = true;
    static long spins;

    public static void main(String[] args) throws InterruptedException {
        Thread other = new Thread(() -> spins++);
        other.start();
        other.join();
        Thread main = Thread.currentThread();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            running = false;
            try {
                main.join();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            System.out.println("hook joined main");
        }, "hook"));
        System.out.println("ready");
        while (running) {
            spins++;
        }
    }
}
