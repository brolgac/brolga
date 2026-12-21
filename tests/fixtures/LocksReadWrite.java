import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Threads that share a ReentrantReadWriteLock: readers together, a writer waiting for them, a fair
 * reader waiting behind a queued writer, an untimed tryLock that takes a free read lock past it,
 * readers let in when that writer gives up, downgrading, a refused upgrade, and the toString
 * forms. Each step waits for the state it needs, so the output depends only on what the API
 * documentation specifies.
 */
public class LocksReadWrite {
    static void queued(ReentrantReadWriteLock lock, Thread t) {
        while (!lock.hasQueuedThread(t)) {
            Thread.yield();
        }
    }

    static Thread start(String name, Runnable body) {
        return Thread.ofVirtual().name(name).start(body);
    }

    static String text(Object lock) {
        return lock.toString().replaceAll("@[0-9a-f]+", "@H");
    }

    static void readersTogether() throws InterruptedException {
        System.out.println("readers together, a writer waits for them");
        ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
        lock.readLock().lock();
        Thread r2 = start("r2", () -> {
            System.out.println("  r2 tryLock read: " + lock.readLock().tryLock() + ", readers " + lock.getReadLockCount());
            lock.readLock().unlock();
        });
        r2.join();
        Thread w = start("w", () -> {
            lock.writeLock().lock();
            System.out.println("  w took the write lock, readers " + lock.getReadLockCount());
            lock.writeLock().unlock();
        });
        queued(lock, w);
        System.out.println("  " + text(lock));
        System.out.println("  " + text(lock.readLock()));
        lock.readLock().unlock();
        w.join();
        System.out.println("  " + text(lock.writeLock()));
    }

    static void fairReaderBehindWriter() throws InterruptedException {
        System.out.println("a fair reader waits behind a queued writer");
        ReentrantReadWriteLock lock = new ReentrantReadWriteLock(true);
        lock.readLock().lock();
        Thread w = start("w", () -> {
            lock.writeLock().lock();
            System.out.println("  w took the write lock");
            lock.writeLock().unlock();
        });
        queued(lock, w);
        Thread r = start("r", () -> {
            lock.readLock().lock();
            System.out.println("  r took the read lock, write locked " + lock.isWriteLocked());
            lock.readLock().unlock();
        });
        queued(lock, r);
        System.out.println("  queue length " + lock.getQueueLength());
        Thread t = start("t", () -> {
            boolean took = lock.readLock().tryLock();
            System.out.println("  t untimed tryLock read past the writer: " + took);
            if (took) {
                lock.readLock().unlock();
            }
        });
        t.join();
        lock.readLock().unlock();
        w.join();
        r.join();
    }

    static volatile boolean writerTook;
    static volatile boolean readerTook;

    /**
     * W and r report through fields, printed once both have ended, since nothing orders their own
     * prints. W can run out of time before main sees it or r queued, so main also stops looking
     * once that thread has ended; the output is the same either way.
     */
    static void writerGivesUp() throws InterruptedException {
        System.out.println("readers go in when the writer ahead of them gives up");
        ReentrantReadWriteLock lock = new ReentrantReadWriteLock(true);
        lock.readLock().lock();
        Thread w = start("w", () -> {
            try {
                writerTook = lock.writeLock().tryLock(50, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        });
        while (!lock.hasQueuedThread(w) && w.isAlive()) {
            Thread.yield();
        }
        Thread r = start("r", () -> {
            lock.readLock().lock();
            readerTook = true;
            lock.readLock().unlock();
        });
        while (!lock.hasQueuedThread(r) && r.isAlive()) {
            Thread.yield();
        }
        w.join();
        r.join();
        System.out.println("  w tryLock write 50ms: " + writerTook);
        System.out.println("  r took the read lock: " + readerTook);
        System.out.println("  queue length " + lock.getQueueLength());
        lock.readLock().unlock();
    }

    static void downgrade() throws InterruptedException {
        System.out.println("downgrading, and a refused upgrade");
        ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
        lock.writeLock().lock();
        lock.readLock().lock();
        lock.writeLock().unlock();
        Thread other = start("other", () -> {
            boolean read = lock.readLock().tryLock();
            System.out.println("  other read " + read + ", write " + lock.writeLock().tryLock());
            if (read) {
                lock.readLock().unlock();
            }
        });
        other.join();
        System.out.println("  upgrade: " + lock.writeLock().tryLock() + ", read holds " + lock.getReadHoldCount());
        lock.readLock().unlock();
        System.out.println("  " + text(lock));
    }

    static void interruptedWriter() throws InterruptedException {
        System.out.println("an interrupted writer leaves the queue");
        ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
        lock.readLock().lock();
        Thread w = start("w", () -> {
            try {
                lock.writeLock().lockInterruptibly();
                System.out.println("  w took it");
            } catch (InterruptedException e) {
                System.out.println("  w interrupted, write holds " + lock.getWriteHoldCount());
            }
        });
        queued(lock, w);
        w.interrupt();
        w.join();
        System.out.println("  queued " + lock.hasQueuedThreads());
        lock.readLock().unlock();
    }

    public static void main(String[] args) throws Exception {
        Thread.ofVirtual().start(() -> {
            try {
                readersTogether();
                fairReaderBehindWriter();
                writerGivesUp();
                downgrade();
                interruptedWriter();
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }).join();
    }
}
