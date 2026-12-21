/**
 * One task waits with a timeout, and another interrupts it while it waits. The JVM ends the
 * wait with {@code InterruptedException}, which clears the status, and prints {@code interrupted}
 * then {@code true false}.
 */
public class TaskWake {
    static final Object o = new Object();
    static volatile boolean ready;
    static Thread waiter;
    public static void main(String[] args) {
        Tasks.start(() -> {
            synchronized (o) {
                waiter = Thread.currentThread();
                ready = true;
                try {
                    o.wait(500);
                    System.out.println("returned");
                } catch (InterruptedException e) {
                    System.out.println("interrupted");
                }
                System.out.println(Thread.holdsLock(o) + " " + Thread.interrupted());
            }
        });
        while (!ready) Tasks.yieldNow();
        synchronized (o) { waiter.interrupt(); }
        while (Tasks.live() != 0) Tasks.yieldNow();
    }
}
