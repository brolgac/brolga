package java.util.concurrent;

import java.util.ArrayDeque;
import java.util.concurrent.locks.LockSupport;
import brolga.internal.Scheduler;
import brolga.internal.WaitQueue;

/**
 * Where a future's {@code Async} stages run when given no executor: daemon threads named as the
 * JDK's common pool names them. One fewer than the processors run at once, and at least one. A
 * worker that waits for a future does not count, so a stage that waits for another cannot stall
 * the pool.
 */
final class CommonPool implements Executor {
    static final CommonPool INSTANCE = new CommonPool();

    private final int parallelism = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
    private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
    private final ArrayDeque<Worker> idle = new ArrayDeque<>();
    /** The workers running or ready to run a task. */
    private int active;
    private int started;

    private CommonPool() {
        Completions.poolThread = new ThreadLocal<>();
        WaitQueue.poolPark = CommonPool::park;
    }

    static void park(Object blocker) {
        Completions.park(blocker, 0);
    }

    private final class Worker implements Runnable, Completions.PoolThread {
        private final Thread thread;
        private boolean woken;

        Worker(int number) {
            // The JDK's common pool threads inherit no thread locals.
            thread = Thread.ofPlatform()
                    .name("ForkJoinPool.commonPool-worker-" + number)
                    .daemon(true)
                    .priority(Thread.NORM_PRIORITY)
                    .inheritInheritableThreadLocals(false)
                    .unstarted(this);
        }

        @Override
        public void run() {
            Completions.poolThread.set(this);
            try {
                while (true) {
                    Runnable task = active > parallelism ? null : queue.poll();
                    if (task == null) {
                        active--;
                        woken = false;
                        idle.add(this);
                        while (!woken) {
                            idleCommonPoolWorker();
                        }
                        continue;
                    }
                    Thread.interrupted();
                    task.run();
                }
            } finally {
                // Only a task's throwable leaves the loop.
                active--;
                signal();
            }
        }

        @Override
        public void parking() {
            active--;
            try {
                signal();
            } catch (Throwable t) {
                active++;
                throw t;
            }
        }

        @Override
        public void parked() {
            active++;
        }
    }

    @Override
    public void execute(Runnable task) {
        queue.add(task);
        signal();
    }

    /** Readies a worker when a task waits and another may run. */
    private void signal() {
        if (queue.isEmpty() || active >= parallelism) {
            return;
        }
        active++;
        Worker worker = idle.poll();
        if (worker == null) {
            boolean running = false;
            try {
                new Worker(++started).thread.start();
                running = true;
            } finally {
                if (!running) {
                    active--;
                }
            }
        } else {
            worker.woken = true;
            LockSupport.unpark(worker.thread);
        }
    }

    /** Parks a worker with no task. The deadlock report names this method. */
    private static void idleCommonPoolWorker() {
        Thread.interrupted();
        Scheduler.park(0);
    }
}
