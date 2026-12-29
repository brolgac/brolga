import java.util.concurrent.DelayQueue;
import java.util.concurrent.LinkedTransferQueue;
import java.util.concurrent.PriorityBlockingQueue;

/** Four threads that wait for good on queues without a limit, one of them with its element queued. */
public class UnboundedQueuesDeadlock {
    interface Body {
        void run() throws InterruptedException;
    }

    static void start(String name, Body body) {
        new Thread(() -> {
            try {
                body.run();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        }, name).start();
    }

    public static void main(String[] args) throws InterruptedException {
        LinkedTransferQueue<String> sent = new LinkedTransferQueue<>();
        start("sender", () -> sent.transfer("a"));
        start("priority", () -> new PriorityBlockingQueue<String>().take());
        start("delay", () -> new DelayQueue<>().take());
        System.out.println("waiting");
        new LinkedTransferQueue<String>().take();
    }
}
