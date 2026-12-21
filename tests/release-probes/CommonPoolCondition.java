import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

// Common-pool tasks wait on a condition that only a later common-pool task signals.
public class CommonPoolCondition {
    static boolean go;

    public static void main(String[] args) throws Exception {
        ReentrantLock lock = new ReentrantLock();
        Condition condition = lock.newCondition();
        for (int i = 0; i < Runtime.getRuntime().availableProcessors(); i++) {
            CompletableFuture.runAsync(() -> {
                lock.lock();
                while (!go) {
                    condition.awaitUninterruptibly();
                }
                lock.unlock();
            });
        }
        CompletableFuture<Void> signal = CompletableFuture.runAsync(() -> {
            lock.lock();
            go = true;
            condition.signalAll();
            lock.unlock();
        });
        try {
            signal.get(3, TimeUnit.SECONDS);
            System.out.println("the signalling task ran");
        } catch (TimeoutException e) {
            System.out.println("the signalling task did not run");
        }
    }
}
