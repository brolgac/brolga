/**
 * A field read before {@code Object.wait} is read again after it. Main holds the lock, starts a
 * task that changes the field under the same lock, and waits until the change shows. A load
 * reused across the wait would loop for good, which the scheduler reports as a deadlock.
 */
public class WaitLoads {
    static final Object lock = new Object();
    static final Cell cell = new Cell();

    static final class Cell {
        int value;
    }

    public static void main(String[] args) throws InterruptedException {
        cell.value = 1;
        synchronized (lock) {
            int before = cell.value;
            Tasks.start(() -> {
                synchronized (lock) {
                    cell.value = 2;
                    lock.notify();
                }
            });
            while (cell.value == 1) {
                lock.wait();
            }
            System.out.println(before + " " + cell.value);
        }
        while (Tasks.live() > 0) {
            Tasks.yieldNow();
        }
    }
}
