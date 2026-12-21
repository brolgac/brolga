import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

// What awaitNanos returns for a timeout far below zero.
public class AwaitNanosFarPast {
    public static void main(String[] args) throws Exception {
        ReentrantLock lock = new ReentrantLock();
        Condition condition = lock.newCondition();
        lock.lock();
        long left = condition.awaitNanos(-1_000_000_000L);
        System.out.println("Long.MIN_VALUE: " + (left == Long.MIN_VALUE));
        System.out.println("the timeout less the time elapsed: "
                + (left <= -1_000_000_000L && left > -2_000_000_000L));
        lock.unlock();
    }
}
