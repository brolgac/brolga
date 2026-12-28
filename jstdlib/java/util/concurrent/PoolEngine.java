package java.util.concurrent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.LockSupport;
import brolga.internal.PoolSettings;
import brolga.internal.Scheduler;
import brolga.internal.ThreadAccess;
import brolga.internal.Threads;
import brolga.internal.WaitQueue;

/**
 * The part of a {@link ForkJoinPool} that runs queued work on its workers. A program that names
 * no fork/join class has one of these as the common pool of {@code CompletableFuture}, and links
 * none of the rest.
 *
 * <p>All threads take turns on one OS thread and switch only where one waits, so a method here
 * runs whole except where it calls code of the program. The fields are in order before every such
 * call, and nothing read before one is trusted after it.
 *
 * <p>Up to {@code parallelism} workers are busy at once. A worker that waits for a task, a
 * future, a queue or a managed blocker does not count, so an idle one can be readied in its
 * place. A thread beyond the parallelism is made only while fewer than {@code minimumRunnable}
 * are unblocked, up to {@code maximum} threads. Parallel streams do not use pools.
 */
class PoolEngine extends AbstractExecutorService {
    /** The most threads a pool has. */
    static final int MAX_THREADS = 32767;

    /** The common pool of a program that names no fork/join class. */
    private static PoolEngine engine;

    /** What the pool knows of one of its threads. */
    static final class Worker implements Completions.PoolThread {
        final PoolEngine pool;
        Thread thread;
        /** Waiting for work, in the pool's idle list. */
        boolean idle;
        /** Set by the pool to end the wait for work. */
        boolean woken;
        /** How deep in waits that another worker may stand in for. */
        int blocked;

        Worker(PoolEngine pool, Thread thread) {
            this.pool = pool;
            this.thread = thread;
        }

        @Override
        public void parking() {
            pool.parking(this);
        }

        @Override
        public void parked() {
            pool.parked(this);
        }
    }

    int parallelism;
    final int maximum;
    private final int minimumRunnable;
    /** The workers inside a wait that another may stand in for. */
    private int blockedWorkers;
    /** Submissions from threads that are not workers of this pool. */
    @SuppressWarnings("this-escape") // The queue only keeps the reference.
    final TaskQueue submissions = new TaskQueue(this);
    /** The entries in all the queues of this pool. */
    int queued;

    final ArrayDeque<Worker> idle = new ArrayDeque<>();
    /** The workers that are running or ready to run, and the threads being made. */
    int active;
    /** The threads being made now. */
    int starting;
    /** Set once a pool that was shut down has no more to do, so its workers leave. */
    boolean ending;
    /** The threads this pool has started, which only {@link ForkJoinPool} ever ends. */
    private int started;

    PoolEngine(int parallelism, int maximum, int minimumRunnable) {
        this.parallelism = parallelism;
        this.maximum = maximum;
        this.minimumRunnable = minimumRunnable;
        if (Completions.poolThread == null) {
            Completions.poolThread = new ThreadLocal<>();
            WaitQueue.poolPark = PoolEngine::parkForPool;
        }
    }

    private static void parkForPool(Object blocker) {
        Completions.park(blocker, 0);
    }

    static PoolEngine engine() {
        if (engine == null) {
            refuseNamedClasses();
            int parallelism = commonParallelism();
            engine = new PoolEngine(parallelism, parallelism + commonSpares(), 1);
        }
        return engine;
    }

    // The common pool's system properties.

    /**
     * The properties as they were when first asked for. A JVM reads them as the pool's class is
     * initialized, so what the program sets or clears later changes nothing.
     */
    static final class CommonSettings {
        static final long PARALLELISM = setting(PoolSettings.PARALLELISM);
        static final long MAXIMUM_SPARES = setting(PoolSettings.MAXIMUM_SPARES);
        static final long THREAD_FACTORY = setting(PoolSettings.THREAD_FACTORY);
        static final long EXCEPTION_HANDLER = setting(PoolSettings.EXCEPTION_HANDLER);

        /** Reads them, if they were not read before. */
        static void read() {
        }
    }

    /**
     * A factory or handler named by a system property cannot be found by a compiled program, so
     * the property is refused.
     */
    static void refuseNamedClasses() {
        if (CommonSettings.THREAD_FACTORY != PoolSettings.ABSENT) {
            refuse("threadFactory");
        }
        if (CommonSettings.EXCEPTION_HANDLER != PoolSettings.ABSENT) {
            refuse("exceptionHandler");
        }
    }

    private static void refuse(String name) {
        throw new UnsupportedOperationException("the system property "
                + "java.util.concurrent.ForkJoinPool.common." + name
                + " names a class, which is not supported");
    }

    /** A negative parallelism or 0 gives 1, as a JVM shows. */
    static int commonParallelism() {
        long set = CommonSettings.PARALLELISM;
        if (set == PoolSettings.ABSENT) {
            set = Runtime.getRuntime().availableProcessors() - 1;
        }
        return (int) Math.max(1, Math.min(MAX_THREADS, set));
    }

    /** 256 spares unless set; a JVM shows none for a negative number. */
    static int commonSpares() {
        long set = CommonSettings.MAXIMUM_SPARES;
        return set == PoolSettings.ABSENT ? 256 : (int) Math.max(0, Math.min(MAX_THREADS, set));
    }

    /** The value of a common-pool property now, as {@link PoolSettings#parse} gives it. */
    private static long setting(int which) {
        if (Threads.systemProperties()) {
            // The program can change its properties, so they are asked.
            return PoolSettings.parse(which, System.getProperty(PoolSettings.name(which)));
        }
        return PoolSettings.launched(which);
    }

    // Queueing.

    @Override
    public void execute(Runnable task) {
        Objects.requireNonNull(task);
        push(new Work.Plain(task), submissions);
    }

    /** Queues a new entry and readies a worker for it. */
    final void push(Work work, TaskQueue queue) {
        queue.add(work);
        signal();
    }

    // Workers.

    /**
     * Readies a worker when work waits and fewer than {@code parallelism} are busy. A thread is
     * made for it while the pool has fewer than that, or too few unblocked.
     */
    final void signal() {
        if (queued == 0 || active >= parallelism || ending) {
            return;
        }
        Worker worker = idle.poll();
        if (worker != null) {
            wake(worker);
        } else if (size() + starting < maximum
                && (size() + starting < parallelism || tooFewUnblocked())) {
            growByOne();
        }
    }

    private boolean tooFewUnblocked() {
        return size() + starting - blockedWorkers < minimumRunnable;
    }

    final void wake(Worker worker) {
        worker.idle = false;
        worker.woken = true;
        active++;
        LockSupport.unpark(worker.thread);
    }

    /** What making or starting a thread throws reaches the caller, and the work stays queued. */
    private void growByOne() {
        active++;
        starting++;
        boolean done = false;
        try {
            done = startWorker();
        } finally {
            starting--;
            if (!done) {
                active--;
                noWorkerStarted();
            }
        }
    }

    /** Starts one more thread, and returns whether there is one. */
    boolean startWorker() {
        Worker worker = new Worker(this, null);
        // The JDK's common pool threads inherit no thread locals.
        worker.thread = Thread.ofPlatform()
                .name("ForkJoinPool.commonPool-worker-" + (started + 1))
                .daemon(true)
                .priority(Thread.NORM_PRIORITY)
                .inheritInheritableThreadLocals(false)
                .unstarted(() -> {
                    Completions.poolThread.set(worker);
                    runWorker(worker);
                });
        worker.thread.start();
        started++;
        return true;
    }

    /** How many threads the pool has. */
    int size() {
        return started;
    }

    /** The loop of a worker's thread. */
    final void runWorker(Worker worker) {
        while (true) {
            Work work = active > parallelism ? null : next(worker);
            if (work != null) {
                run(worker, work);
            } else if (ending || !waitForWork(worker)) {
                return;
            }
        }
    }

    /** Takes a worker's next entry out of its queue, or null. */
    Work next(Worker worker) {
        Work work = submissions.oldest;
        if (work != null) {
            submissions.remove(work);
        }
        return work;
    }

    /** Runs one entry; no task sees the interrupt status that the one before it left. */
    final void run(Worker worker, Work work) {
        Thread.interrupted();
        try {
            work.run();
        } catch (Throwable thrown) {
            report(worker, thrown);
        }
    }

    /** What escaped a worker is treated as the thread's own, and the thread goes on. */
    void report(Worker worker, Throwable thrown) {
        ThreadAccess.threads.dispatchUncaught(worker.thread, thrown);
    }

    /** Waits until there may be work; false when the worker is to leave. */
    private boolean waitForWork(Worker worker) {
        active--;
        worker.idle = true;
        worker.woken = false;
        idle.add(worker);
        becameIdle();
        return park(worker);
    }

    /** Parks an idle worker until it is woken; false when it is to leave instead. */
    boolean park(Worker worker) {
        while (!worker.woken) {
            idleForkJoinWorker(0);
        }
        return true;
    }

    /** Parks a worker with no work. The deadlock report names this method. */
    static void idleForkJoinWorker(long nanos) {
        Thread.interrupted();
        Scheduler.park(nanos);
    }

    /** A pool that waits for quiescence, or can shut down, looks here. */
    void becameIdle() {
    }

    void noWorkerStarted() {
    }

    /** A worker is about to wait: another may stand in for it. */
    final void parking(Worker worker) {
        if (worker.blocked++ > 0) {
            return;
        }
        active--;
        blockedWorkers++;
        boolean replaced = false;
        try {
            standIn();
            replaced = true;
        } finally {
            if (!replaced) {
                parked(worker);
            }
        }
    }

    /**
     * An idle worker will do. With none and too few unblocked, a spare is made, whether or not
     * work waits; at {@code maximum} the wait is refused unless the pool is saturated.
     */
    private void standIn() {
        if (!idle.isEmpty() || !tooFewUnblocked()) {
            signal();
        } else if (size() + starting >= maximum) {
            if (!saturated()) {
                throw new RejectedExecutionException("Thread limit exceeded replacing blocked worker");
            }
        } else if (!ending) {
            growByOne();
        }
    }

    final void parked(Worker worker) {
        if (--worker.blocked == 0) {
            active++;
            blockedWorkers--;
        }
    }

    /** Whether a worker may wait although no other can stand in for it. */
    boolean saturated() {
        return false;
    }

    // As an executor service this is a common pool, which nothing shuts down.

    boolean isCommon() {
        return true;
    }

    @Override
    public void shutdown() {
    }

    @Override
    public List<Runnable> shutdownNow() {
        return new ArrayList<>();
    }

    @Override
    public boolean isShutdown() {
        return false;
    }

    @Override
    public boolean isTerminated() {
        return false;
    }

    /**
     * A common pool never terminates: this waits for quiescence and returns false. An interrupt
     * ends the wait; a quiet pool does not look at it.
     */
    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        long end = System.nanoTime() + Math.max(0, unit.toNanos(timeout));
        if (quiet()) {
            return false;
        }
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        // Rarely called, so it asks again and again rather than have every worker tell it.
        while (!quiet() && end - System.nanoTime() > 0) {
            Thread.sleep(1);
        }
        return false;
    }

    private boolean quiet() {
        return queued == 0 && starting == 0 && idle.size() == size();
    }

    @Override
    public void close() {
        if (!isCommon()) {
            super.close();
        }
    }
}
