import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A pool may call its thread factory while a worker is about to wait. What the worker waits for
 * happens inside that call, which waits as well: the worker still wakes.
 */
public class ForkJoinFactoryWakeUp {
    interface Wait {
        void run() throws Exception;
    }

    static void test(String name, Wait inWorker, Wait fromMain) throws Exception {
        var inFactory = new CountDownLatch(1);
        var gate = new Semaphore(0);
        var made = new AtomicInteger();
        var pool = new ForkJoinPool(1, owner -> {
            if (made.incrementAndGet() == 2) {
                inFactory.countDown();
                gate.acquireUninterruptibly();
            }
            return ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(owner);
        }, null, false);
        Future<String> waiting = pool.submit(() -> {
            inWorker.run();
            return "woke";
        });
        // Not every pool calls the factory here, so this goes on after a while.
        inFactory.await(300, TimeUnit.MILLISECONDS);
        fromMain.run();
        gate.release();
        System.out.println(name + " " + waiting.get(20, TimeUnit.SECONDS));
        pool.shutdown();
    }

    public static void main(String[] args) throws Exception {
        var latch = new CountDownLatch(1);
        test("latch", latch::await, latch::countDown);
        var permits = new Semaphore(0);
        test("semaphore", permits::acquire, permits::release);
        var queue = new LinkedBlockingQueue<Integer>();
        test("queue", queue::take, () -> queue.add(1));
        var future = new CompletableFuture<Integer>();
        test("future", future::get, () -> future.complete(1));
        var lock = new ReentrantLock();
        var changed = lock.newCondition();
        var done = new AtomicBoolean();
        test("condition", () -> {
            lock.lock();
            try {
                while (!done.get()) {
                    changed.await();
                }
            } finally {
                lock.unlock();
            }
        }, () -> {
            lock.lock();
            try {
                done.set(true);
                changed.signal();
            } finally {
                lock.unlock();
            }
        });
        var flag = new AtomicBoolean();
        var worker = new CompletableFuture<Thread>();
        test("park", () -> {
            worker.complete(Thread.currentThread());
            while (!flag.get()) {
                LockSupport.park();
            }
        }, () -> {
            flag.set(true);
            LockSupport.unpark(worker.get());
        });
    }
}
