import java.util.concurrent.locks.ReentrantLock;

// Who gets a released nonfair lock and a released monitor when three threads wait.
public class WaiterOrder {
    public static void main(String[] args) throws Exception {
        ReentrantLock lock = new ReentrantLock();
        StringBuilder order = new StringBuilder("lock");
        Thread[] threads = new Thread[3];
        lock.lock();
        for (int i = 0; i < 3; i++) {
            int id = i + 1;
            threads[i] = new Thread(() -> {
                lock.lock();
                order.append(' ').append(id);
                lock.unlock();
            });
            threads[i].start();
            while (threads[i].getState() != Thread.State.WAITING) {
                Thread.sleep(1);
            }
        }
        lock.unlock();
        for (Thread thread : threads) {
            thread.join();
        }
        System.out.println(order);

        Object monitor = new Object();
        StringBuilder entered = new StringBuilder("monitor");
        synchronized (monitor) {
            for (int i = 0; i < 3; i++) {
                int id = i + 1;
                threads[i] = new Thread(() -> {
                    synchronized (monitor) {
                        entered.append(' ').append(id);
                    }
                });
                threads[i].start();
                while (threads[i].getState() != Thread.State.BLOCKED) {
                    Thread.sleep(1);
                }
            }
        }
        for (Thread thread : threads) {
            thread.join();
        }
        System.out.println(entered);
    }
}
