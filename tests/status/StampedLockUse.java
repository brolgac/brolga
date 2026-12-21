import java.util.concurrent.locks.StampedLock;

/** Missing: `StampedLock`, with its optimistic reads. */
public class StampedLockUse {
    public static void main(String[] args) {
        StampedLock lock = new StampedLock();
        long stamp = lock.tryOptimisticRead();
        System.out.println(lock.validate(stamp));
    }
}
