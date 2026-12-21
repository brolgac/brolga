import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * A lock's own bookkeeping calls none of the methods a subclass may override: a {@code Condition}
 * finds the holder without them, and {@code lockInterruptibly} does not go through {@code lock}.
 */
public class LocksOverrides {
    static final class Held extends ReentrantLock {
        @Override
        public boolean isHeldByCurrentThread() {
            System.out.println("  isHeldByCurrentThread");
            return false;
        }

        @Override
        public void lock() {
            System.out.println("  lock");
            super.lock();
        }
    }

    static final class Written extends ReentrantReadWriteLock {
        @Override
        public boolean isWriteLockedByCurrentThread() {
            System.out.println("  isWriteLockedByCurrentThread");
            return false;
        }
    }

    static final class Read extends ReentrantReadWriteLock.ReadLock {
        Read(ReentrantReadWriteLock lock) {
            super(lock);
        }

        @Override
        public void lock() {
            System.out.println("  ReadLock.lock");
            super.lock();
        }
    }

    static final class Write extends ReentrantReadWriteLock.WriteLock {
        Write(ReentrantReadWriteLock lock) {
            super(lock);
        }

        @Override
        public boolean isHeldByCurrentThread() {
            System.out.println("  WriteLock.isHeldByCurrentThread");
            return false;
        }

        @Override
        public void lock() {
            System.out.println("  WriteLock.lock");
            super.lock();
        }
    }

    static void waits(Condition condition) throws InterruptedException {
        condition.signal();
        condition.signalAll();
        condition.awaitNanos(1000);
        System.out.println("signalled and waited");
    }

    public static void main(String[] args) throws InterruptedException {
        Held lock = new Held();
        Condition condition = lock.newCondition();
        lock.lockInterruptibly();
        waits(condition);
        lock.unlock();

        Written written = new Written();
        Condition writing = written.writeLock().newCondition();
        written.writeLock().lockInterruptibly();
        waits(writing);
        // A write lock of the program's own, over the same lock.
        waits(new Write(written).newCondition());
        written.writeLock().unlock();

        Read read = new Read(written);
        read.lockInterruptibly();
        read.unlock();
        Write write = new Write(written);
        write.lockInterruptibly();
        write.unlock();
        System.out.println("read holds " + written.getReadHoldCount() + ", write locked " + written.isWriteLocked());
    }
}
