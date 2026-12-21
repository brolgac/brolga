import java.util.concurrent.locks.ReentrantLock;

/**
 * Main returns holding a {@code ReentrantLock}, and the shutdown hook asks for it. No thread can
 * ever release it, so the JVM waits for good.
 */
public class HookLocksHeldByMain {
    public static void main(String[] args) {
        ReentrantLock held = new ReentrantLock();
        held.lock();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            held.lock();
            System.out.println("hook took the lock");
        }, "hook"));
        System.out.println("main returns");
    }
}
