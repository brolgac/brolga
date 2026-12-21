import java.util.Date;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * ReentrantLock, ReentrantReadWriteLock and their conditions, used by the one thread that runs
 * and by a shutdown hook, which the JVM runs as another thread. Hash codes and elapsed times are
 * not printed, and an implicit NullPointerException prints without its message.
 */
public class LocksOneThread {
    interface Step {
        Object run() throws Exception;
    }

    static void show(String label, Step step) {
        try {
            System.out.println(label + ": " + step.run());
        } catch (Exception e) {
            boolean implicit = e instanceof NullPointerException && (e.getMessage() == null || e.getMessage().startsWith("Cannot "));
            System.out.println(label + ": " + e.getClass().getName() + (implicit ? "" : ": " + e.getMessage()));
        }
    }

    static String text(Object o) {
        return o.toString().replaceAll("@[0-9a-f]+", "@H");
    }

    static void interrupted(String label, Step step) {
        Thread.currentThread().interrupt();
        show(label, step);
        System.out.println("  still interrupted: " + Thread.interrupted());
    }

    public static void main(String[] args) {
        ReentrantLock lock = new ReentrantLock();
        System.out.println(text(lock) + " fair=" + lock.isFair() + " holds=" + lock.getHoldCount());
        show("unlock free", () -> { lock.unlock(); return null; });
        lock.lock();
        lock.lock();
        System.out.println(text(lock) + " holds=" + lock.getHoldCount() + " mine=" + lock.isHeldByCurrentThread() + " locked=" + lock.isLocked());
        lock.unlock();
        System.out.println("one left: " + lock.getHoldCount() + " " + lock.isLocked());
        lock.unlock();
        System.out.println(text(lock) + " holds=" + lock.getHoldCount());
        show("unlock again", () -> { lock.unlock(); return null; });
        show("tryLock", () -> lock.tryLock());
        show("tryLock reentrant", () -> lock.tryLock());
        show("tryLock timed reentrant", () -> lock.tryLock(10, TimeUnit.MILLISECONDS));
        show("tryLock timed zero", () -> lock.tryLock(0, TimeUnit.SECONDS));
        System.out.println("holds=" + lock.getHoldCount());
        for (int i = lock.getHoldCount(); i > 0; i--) {
            lock.unlock();
        }
        show("tryLock timed null unit", () -> lock.tryLock(1, null));
        System.out.println("fair lock: " + new ReentrantLock(true).isFair() + " " + text(new ReentrantLock(true)));
        System.out.println("queue: " + lock.hasQueuedThreads() + " " + lock.getQueueLength() + " " + lock.hasQueuedThread(Thread.currentThread()));
        show("hasQueuedThread null", () -> lock.hasQueuedThread(null));

        Condition condition = lock.newCondition();
        show("await not held", () -> { condition.await(); return null; });
        show("awaitNanos not held", () -> condition.awaitNanos(-1));
        show("awaitUninterruptibly not held", () -> { condition.awaitUninterruptibly(); return null; });
        show("await timed not held", () -> condition.await(1, TimeUnit.MILLISECONDS));
        show("awaitUntil not held", () -> condition.awaitUntil(new Date(0)));
        show("signal not held", () -> { condition.signal(); return null; });
        show("signalAll not held", () -> { condition.signalAll(); return null; });
        show("hasWaiters not held", () -> lock.hasWaiters(condition));
        show("hasWaiters null", () -> lock.hasWaiters(null));
        show("hasWaiters foreign", () -> lock.hasWaiters(new ReentrantLock().newCondition()));
        show("waitQueueLength foreign", () -> lock.getWaitQueueLength(new ReentrantLock().newCondition()));
        interrupted("await interrupted, not held", () -> { condition.await(); return null; });
        lock.lock();
        show("hasWaiters", () -> lock.hasWaiters(condition));
        show("waitQueueLength", () -> lock.getWaitQueueLength(condition));
        show("signal", () -> { condition.signal(); condition.signalAll(); return "ok"; });
        show("awaitNanos(0) is not positive", () -> condition.awaitNanos(0) <= 0);
        show("awaitNanos(-5) is not positive", () -> condition.awaitNanos(-5) <= 0);
        show("awaitNanos(2ms) used up", () -> {
            long start = System.nanoTime();
            long left = condition.awaitNanos(2_000_000);
            return (System.nanoTime() - start >= 2_000_000) + " " + (left <= 0);
        });
        show("await(5ms)", () -> condition.await(5, TimeUnit.MILLISECONDS));
        show("await(0)", () -> condition.await(0, TimeUnit.SECONDS));
        show("awaitUntil past", () -> condition.awaitUntil(new Date(0)));
        show("awaitUntil soon", () -> condition.awaitUntil(new Date(System.currentTimeMillis() + 3)));
        show("await null unit", () -> condition.await(1, null));
        show("awaitUntil null", () -> condition.awaitUntil(null));
        interrupted("await interrupted", () -> { condition.await(); return null; });
        interrupted("awaitNanos interrupted", () -> condition.awaitNanos(5));
        interrupted("awaitNanos(0) interrupted", () -> condition.awaitNanos(0));
        interrupted("await timed interrupted", () -> condition.await(5, TimeUnit.MILLISECONDS));
        interrupted("awaitUntil interrupted", () -> condition.awaitUntil(new Date(0)));
        System.out.println("holds after waits: " + lock.getHoldCount());
        lock.unlock();
        interrupted("lock while interrupted", () -> { lock.lock(); return lock.getHoldCount(); });
        lock.unlock();
        interrupted("lockInterruptibly", () -> { lock.lockInterruptibly(); return null; });
        System.out.println("locked: " + lock.isLocked());
        interrupted("tryLock() while interrupted", () -> lock.tryLock());
        lock.unlock();
        interrupted("tryLock timed while interrupted", () -> lock.tryLock(1, TimeUnit.MILLISECONDS));
        System.out.println("locked: " + lock.isLocked());

        ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
        System.out.println(text(rw) + "\n" + text(rw.readLock()) + "\n" + text(rw.writeLock()));
        System.out.println(rw.isFair() + " " + new ReentrantReadWriteLock(true).isFair());
        rw.readLock().lock();
        rw.readLock().lock();
        System.out.println(text(rw) + " readers=" + rw.getReadLockCount() + " mine=" + rw.getReadHoldCount() + " write=" + rw.isWriteLocked() + " " + rw.getWriteHoldCount());
        System.out.println(text(rw.readLock()) + " | " + text(rw.writeLock()));
        show("write tryLock while reading", () -> rw.writeLock().tryLock());
        show("write tryLock timed while reading", () -> rw.writeLock().tryLock(5, TimeUnit.MILLISECONDS));
        show("write unlock not held", () -> { rw.writeLock().unlock(); return null; });
        show("read newCondition", () -> rw.readLock().newCondition());
        show("write newCondition", () -> rw.writeLock().newCondition() != null);
        show("write condition await while reading", () -> rw.writeLock().newCondition().awaitNanos(1));
        rw.readLock().unlock();
        rw.readLock().unlock();
        show("read unlock free", () -> { rw.readLock().unlock(); return null; });
        rw.writeLock().lock();
        rw.writeLock().lock();
        System.out.println(text(rw) + " " + rw.isWriteLocked() + " " + rw.isWriteLockedByCurrentThread() + " " + rw.getWriteHoldCount());
        System.out.println(text(rw.writeLock()) + " holds=" + rw.writeLock().getHoldCount() + " mine=" + rw.writeLock().isHeldByCurrentThread());
        rw.readLock().lock();
        System.out.println("downgrade: " + text(rw) + " read holds=" + rw.getReadHoldCount());
        rw.writeLock().unlock();
        rw.writeLock().unlock();
        System.out.println(text(rw) + " " + rw.isWriteLocked() + " " + rw.getWriteHoldCount());
        show("write tryLock holding read", () -> rw.writeLock().tryLock());
        rw.readLock().unlock();
        ReadWriteLock general = rw;
        Lock read = general.readLock();
        Lock write = general.writeLock();
        read.lock();
        read.unlock();
        write.lock();
        Condition writeCondition = write.newCondition();
        show("write condition awaitNanos", () -> writeCondition.awaitNanos(1000) <= 0);
        show("rw hasWaiters", () -> rw.hasWaiters(writeCondition));
        show("rw waitQueueLength", () -> rw.getWaitQueueLength(writeCondition));
        show("rw hasWaiters null", () -> rw.hasWaiters(null));
        show("rw hasWaiters foreign", () -> rw.hasWaiters(lock.newCondition()));
        write.unlock();
        show("rw hasWaiters not held", () -> rw.hasWaiters(writeCondition));
        System.out.println("rw queue: " + rw.hasQueuedThreads() + " " + rw.getQueueLength() + " " + rw.hasQueuedThread(Thread.currentThread()));
        interrupted("read lockInterruptibly", () -> { read.lockInterruptibly(); return null; });
        interrupted("write lockInterruptibly", () -> { write.lockInterruptibly(); return null; });
        interrupted("read tryLock timed", () -> read.tryLock(1, TimeUnit.MILLISECONDS));
        interrupted("write tryLock timed", () -> write.tryLock(1, TimeUnit.MILLISECONDS));

        System.out.println(TimeUnit.SECONDS.toMillis(3) + " " + TimeUnit.MILLISECONDS.toNanos(7) + " " + TimeUnit.NANOSECONDS.toMicros(4999)
                + " " + TimeUnit.DAYS.convert(49, TimeUnit.HOURS) + " " + TimeUnit.DAYS.toNanos(Long.MAX_VALUE));

        ReentrantLock held = new ReentrantLock();
        ReentrantReadWriteLock heldRw = new ReentrantReadWriteLock();
        held.lock();
        heldRw.writeLock().lock();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("hook: mine=" + held.isHeldByCurrentThread() + " holds=" + held.getHoldCount() + " locked=" + held.isLocked());
            show("hook tryLock", () -> held.tryLock());
            show("hook tryLock timed", () -> held.tryLock(5, TimeUnit.MILLISECONDS));
            show("hook unlock", () -> { held.unlock(); return null; });
            show("hook await", () -> { held.newCondition().await(5, TimeUnit.MILLISECONDS); return null; });
            System.out.println("hook: " + text(held));
            System.out.println("hook rw: " + text(heldRw) + " mine=" + heldRw.isWriteLockedByCurrentThread());
            show("hook rw read tryLock", () -> heldRw.readLock().tryLock());
            show("hook rw write tryLock", () -> heldRw.writeLock().tryLock());
            show("hook rw write unlock", () -> { heldRw.writeLock().unlock(); return null; });
            show("hook rw read unlock", () -> { heldRw.readLock().unlock(); return null; });
        }));
    }
}
