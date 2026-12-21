/**
 * Locks in a program that starts no task and never asks who holds a monitor: it runs with one
 * thread, so its monitors reduce to null checks and it links none of the scheduler.
 */
public class LocksWithoutTasks {
    static final Object lock = new Object();
    static int count;

    static synchronized void bump() {
        count++;
    }

    public static void main(String[] args) {
        for (int i = 0; i < 3; i++) {
            synchronized (lock) {
                bump();
            }
        }
        Object missing = args.length > 5 ? lock : null;
        try {
            synchronized (missing) {
                count = -1;
            }
        } catch (NullPointerException e) {
            System.out.println("null lock: " + e.getClass().getName());
        }
        System.out.println("count " + count);
    }
}
