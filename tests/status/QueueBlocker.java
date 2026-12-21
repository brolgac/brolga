import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.locks.LockSupport;

/** What a thread that waits for an element names as its blocker. */
public class QueueBlocker {
    public static void main(String[] args) throws InterruptedException {
        LinkedBlockingQueue<String> queue = new LinkedBlockingQueue<>();
        Thread waiter = new Thread(() -> {
            try {
                queue.take();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        });
        waiter.start();
        while (LockSupport.getBlocker(waiter) == null) {
            Thread.sleep(1);
        }
        System.out.println(LockSupport.getBlocker(waiter).getClass().getName());
        queue.add("element");
        waiter.join();
    }
}
