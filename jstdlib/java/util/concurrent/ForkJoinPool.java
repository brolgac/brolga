package java.util.concurrent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import java.util.function.Predicate;
import brolga.internal.PoolSettings;
import brolga.internal.ThreadAccess;

/**
 * An executor whose workers each keep a queue of the tasks they fork, and take from the others'
 * when they have none. {@link PoolEngine} has the scheduling; here are the workers a factory
 * makes, their own queues, quiescence with {@code helpQuiesce}, and shutting down.
 */
public class ForkJoinPool extends PoolEngine implements ScheduledExecutorService {
    public interface ForkJoinWorkerThreadFactory {
        ForkJoinWorkerThread newThread(ForkJoinPool pool);
    }

    public interface ManagedBlocker {
        boolean block() throws InterruptedException;

        boolean isReleasable();
    }

    public static final ForkJoinWorkerThreadFactory defaultForkJoinWorkerThreadFactory =
            ForkJoinWorkerThread::new;

    private static final int RUNNING = 0;
    /** Takes no new task from outside, and runs the queued ones. */
    private static final int SHUTDOWN = 1;
    /** Cancels what is queued. */
    private static final int STOPPED = 2;
    private static final int TERMINATED = 3;

    /** The documented default, 60 seconds. */
    private static final long DEFAULT_KEEP_ALIVE = 60_000_000_000L;

    static {
        CommonSettings.read();
    }

    /** Null until the common pool is first asked for. */
    static ForkJoinPool common;
    /** How many pools the program has made. */
    private static int pools;

    private final ForkJoinWorkerThreadFactory factory;
    final Thread.UncaughtExceptionHandler handler;
    final boolean asyncMode;
    private final Predicate<? super ForkJoinPool> saturate;
    private final String workerPrefix;
    /** How long a worker waits for work before it ends; 0 is for good. */
    private final long keepAliveNanos;

    final ArrayList<ForkJoinWorkerThread> workers = new ArrayList<>();
    private int named;
    private long steals;
    private int state;
    /** Made by the threads that wait for termination. */
    private Completions termination;
    /** Made by the threads that wait for quiescence. */
    private Completions quiescence;
    /** Made for the first task with a delay or a time limit. */
    private DelayedTasks delayed;
    private boolean cancelsDelayed;

    public ForkJoinPool() {
        this(Runtime.getRuntime().availableProcessors());
    }

    public ForkJoinPool(int parallelism) {
        this(parallelism, defaultForkJoinWorkerThreadFactory, null, false);
    }

    public ForkJoinPool(int parallelism, ForkJoinWorkerThreadFactory factory,
            Thread.UncaughtExceptionHandler handler, boolean asyncMode) {
        this(parallelism, factory, handler, asyncMode, MAX_THREADS, 1, null, DEFAULT_KEEP_ALIVE,
                null);
    }

    /**
     * {@code corePoolSize} is documented as ignored. A negative {@code minimumRunnable} is taken,
     * as a JVM does, and asks for no spare.
     */
    public ForkJoinPool(int parallelism, ForkJoinWorkerThreadFactory factory,
            Thread.UncaughtExceptionHandler handler, boolean asyncMode, int corePoolSize,
            int maximumPoolSize, int minimumRunnable, Predicate<? super ForkJoinPool> saturate,
            long keepAliveTime, TimeUnit unit) {
        this(parallelism, factory, handler, asyncMode, maximumPoolSize, minimumRunnable, saturate,
                positive(unit.toNanos(keepAliveTime)), null);
    }

    private static long positive(long keepAliveNanos) {
        if (keepAliveNanos <= 0) {
            throw new IllegalArgumentException();
        }
        return keepAliveNanos;
    }

    private ForkJoinPool(int parallelism, ForkJoinWorkerThreadFactory factory,
            Thread.UncaughtExceptionHandler handler, boolean asyncMode, int maximumPoolSize,
            int minimumRunnable, Predicate<? super ForkJoinPool> saturate, long keepAliveNanos,
            String name) {
        super(parallelism, Math.min(maximumPoolSize, MAX_THREADS), minimumRunnable);
        this.keepAliveNanos = keepAliveNanos;
        if (parallelism <= 0 || parallelism > MAX_THREADS || maximumPoolSize < parallelism) {
            throw new IllegalArgumentException();
        }
        this.factory = Objects.requireNonNull(factory);
        this.handler = handler;
        this.asyncMode = asyncMode;
        this.saturate = saturate;
        // A constructor that throws takes no pool number (probe Lifecycle).
        this.workerPrefix = (name != null ? name : "ForkJoinPool-" + ++pools) + "-worker-";
    }

    // The common pool.

    public static ForkJoinPool commonPool() {
        ForkJoinPool pool = common;
        if (pool == null) {
            pool = common = makeCommon();
        }
        return pool;
    }

    private static ForkJoinPool makeCommon() {
        refuseNamedClasses();
        int parallelism = commonParallelism();
        return new ForkJoinPool(parallelism, defaultForkJoinWorkerThreadFactory, null, false,
                parallelism + commonSpares(), 1, null, 0, "ForkJoinPool.commonPool");
    }

    public static int getCommonPoolParallelism() {
        return commonPool().parallelism;
    }

    // Submitting.

    /** Queues work: in a worker of this pool on its own queue, else with the submissions. */
    private void submitWork(Work work) {
        if (Thread.currentThread() instanceof ForkJoinWorkerThread worker && worker.pool == this) {
            push(work, worker.queue);
        } else {
            admit();
            push(work, submissions);
        }
    }

    /** Refuses a task from outside once the pool is shut down. */
    private void admit() {
        if (state != RUNNING
                && !(Thread.currentThread() instanceof ForkJoinWorkerThread worker
                        && worker.pool == this)) {
            throw new RejectedExecutionException();
        }
    }

    public <T> T invoke(ForkJoinTask<T> task) {
        submitWork(task.work());
        return task.join();
    }

    public void execute(ForkJoinTask<?> task) {
        submitWork(task.work());
    }

    @Override
    public void execute(Runnable task) {
        Objects.requireNonNull(task);
        submitWork(task instanceof ForkJoinTask<?> forkJoin ? forkJoin.work() : new Work.Plain(task));
    }

    public <T> ForkJoinTask<T> submit(ForkJoinTask<T> task) {
        return queue(task);
    }

    /** What every {@code submit} does: none calls another a program can override. */
    private <T> ForkJoinTask<T> queue(ForkJoinTask<T> task) {
        submitWork(task.work());
        return task;
    }

    /**
     * From a thread that is no fork/join worker the task is an interruptible adapter, and a
     * checked exception of the callable is its own; from a worker of any pool it is a plain
     * adapter, which wraps one in a {@code RuntimeException}, as a JVM does.
     */
    @Override
    public <T> ForkJoinTask<T> submit(Callable<T> task) {
        boolean inside = Thread.currentThread() instanceof ForkJoinWorkerThread;
        ForkJoinTask<T> adapted = new ForkJoinTask.CallableTask<T>(task, !inside, inside);
        return queue(adapted);
    }

    @Override
    public <T> ForkJoinTask<T> submit(Runnable task, T result) {
        return queue(adapted(task, result));
    }

    @Override
    @SuppressWarnings("unchecked")
    public ForkJoinTask<?> submit(Runnable task) {
        Objects.requireNonNull(task);
        return queue(task instanceof ForkJoinTask<?> forkJoin
                ? (ForkJoinTask<Object>) forkJoin
                : adapted(task, (Object) null));
    }

    /** The task for a submitted {@code Runnable}: interruptible unless a worker submits it. */
    private static <T> ForkJoinTask<T> adapted(Runnable task, T result) {
        return Thread.currentThread() instanceof ForkJoinWorkerThread
                ? ForkJoinTask.adapt(task, result)
                : ForkJoinTask.adaptInterruptible(task, result);
    }

    public <T> ForkJoinTask<T> externalSubmit(ForkJoinTask<T> task) {
        Work work = task.work();
        admit();
        push(work, submissions);
        return task;
    }

    public <T> ForkJoinTask<T> lazySubmit(ForkJoinTask<T> task) {
        Work work = task.work();
        admit();
        TaskQueue queue =
                Thread.currentThread() instanceof ForkJoinWorkerThread worker && worker.pool == this
                        ? worker.queue : submissions;
        queue.add(work);
        return task;
    }

    // Tasks with a delay or a time limit.

    /** "RejectedExecutionException - if the pool is shutdown", also to its own workers. */
    private DelayedTasks delayed() {
        if (state != RUNNING) {
            throw new RejectedExecutionException();
        }
        if (delayed == null) {
            delayed = new DelayedTasks(this, this == common ? Delayer.common()
                    : new Delayer(workerPrefix.replace("-worker-", "-delayScheduler")));
        }
        return delayed;
    }

    @Override
    public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
        return startAction(command, delay, 0, unit, false);
    }

    @Override
    public <V> ScheduledFuture<V> schedule(Callable<V> callable, long delay, TimeUnit unit) {
        Objects.requireNonNull(callable);
        long nanos = unit.toNanos(delay);
        DelayedTasks tasks = delayed();
        DelayedTasks.DelayedCall<V> task = new DelayedTasks.DelayedCall<>(tasks, callable, nanos);
        tasks.start(task);
        return task;
    }

    @Override
    public ScheduledFuture<?> scheduleAtFixedRate(Runnable command, long initialDelay, long period,
            TimeUnit unit) {
        requirePositive(period);
        return startAction(command, initialDelay, period, unit, true);
    }

    @Override
    public ScheduledFuture<?> scheduleWithFixedDelay(Runnable command, long initialDelay, long delay,
            TimeUnit unit) {
        requirePositive(delay);
        return startAction(command, initialDelay, delay, unit, false);
    }

    private static void requirePositive(long period) {
        if (period <= 0) {
            throw new IllegalArgumentException();
        }
    }

    /** A period of zero is for an action that runs once. */
    private ScheduledFuture<?> startAction(Runnable command, long delay, long period, TimeUnit unit,
            boolean even) {
        Objects.requireNonNull(command);
        long delayNanos = unit.toNanos(delay);
        long periodNanos = unit.toNanos(period);
        DelayedTasks tasks = delayed();
        DelayedTasks.DelayedAction task =
                new DelayedTasks.DelayedAction(tasks, command, delayNanos, periodNanos, even);
        tasks.start(task);
        return task;
    }

    /** The limit counts from this call, so also while the task is queued. */
    public <V> ForkJoinTask<V> submitWithTimeout(Callable<V> callable, long timeout, TimeUnit unit,
            Consumer<? super ForkJoinTask<V>> timeoutAction) {
        Objects.requireNonNull(callable);
        long end = Delayer.time(unit.toNanos(timeout));
        DelayedTasks tasks = delayed();
        DelayedTasks.TimedTask<V> task = new DelayedTasks.TimedTask<>(tasks, callable, timeoutAction);
        submitWork(task.work());
        tasks.limit(task, end);
        return task;
    }

    public void cancelDelayedTasksOnShutdown() {
        if (this != common) {
            cancelsDelayed = true;
            if (state != RUNNING && delayed != null) {
                delayed.shutDown(true);
            }
        }
    }

    public long getDelayedTaskCount() {
        return delayed == null ? 0 : delayed.size();
    }

    // By probe, invokeAny hands every task to execute(ForkJoinTask) before it reads a result,
    // and makes no future. The one whose execute throws is cancelled too.
    @Override
    <T> boolean startForAny(Callable<T> task, Ended<T> ended, List<Future<?>> started) {
        ForkJoinTask.AnyTask<T> any = new ForkJoinTask.AnyTask<>(task, ended);
        started.add(any);
        execute((ForkJoinTask<?>) any);
        // By probe, in a stopped pool none runs: only a worker of it gets this far.
        if (stopped()) {
            any.cancel(false);
        }
        return false;
    }

    @Override
    protected <T> RunnableFuture<T> newTaskFor(Runnable runnable, T value) {
        return (RunnableFuture<T>) ForkJoinTask.adaptInterruptible(runnable, value);
    }

    @Override
    protected <T> RunnableFuture<T> newTaskFor(Callable<T> callable) {
        return new ForkJoinTask.CallableTask<T>(callable, true, false);
    }

    // The invokeAll methods. They wait for the last task first, so a worker runs the ones it
    // handed over newest first, in both queue modes.

    @Override
    public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks)
            throws InterruptedException {
        List<Future<T>> futures = handOver(tasks, true);
        try {
            for (int i = futures.size() - 1; i >= 0; i--) {
                Future<T> future = futures.get(i);
                if (!future.isDone()) {
                    try {
                        future.get();
                    } catch (CancellationException | ExecutionException e) {
                        // The future tells it.
                    }
                }
            }
        } finally {
            cancelAll(futures);
        }
        return futures;
    }

    @Override
    public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks, long timeout,
            TimeUnit unit) throws InterruptedException {
        // The limit counts from before the tasks are handed over.
        long end = System.nanoTime() + Math.max(0, unit.toNanos(timeout));
        List<Future<T>> futures = handOver(tasks, true);
        try {
            for (int i = futures.size() - 1; i >= 0; i--) {
                ForkJoinTask<T> task = (ForkJoinTask<T>) futures.get(i);
                if (!task.isDone()) {
                    // An interrupt is reported even when the time is up, and nothing runs after it.
                    if (Thread.interrupted()) {
                        throw new InterruptedException();
                    }
                    if (end - System.nanoTime() > 0) {
                        task.runIfQueued();
                    }
                    if (!task.quietlyJoin(end - System.nanoTime(), TimeUnit.NANOSECONDS)) {
                        break;
                    }
                }
            }
        } finally {
            cancelAll(futures);
        }
        return futures;
    }

    public <T> List<Future<T>> invokeAllUninterruptibly(Collection<? extends Callable<T>> tasks) {
        List<Future<T>> futures = handOver(tasks, false);
        for (int i = futures.size() - 1; i >= 0; i--) {
            ((ForkJoinTask<T>) futures.get(i)).quietlyJoin();
        }
        return futures;
    }

    /**
     * Queues an adapter of each task as soon as it is made. If one cannot be made or queued, those
     * made so far are cancelled.
     */
    private <T> List<Future<T>> handOver(Collection<? extends Callable<T>> tasks,
            boolean interruptible) {
        List<Future<T>> futures = new ArrayList<>(tasks.size());
        boolean done = false;
        try {
            for (Callable<T> task : tasks) {
                ForkJoinTask<T> adapted = interruptible
                        ? ForkJoinTask.adaptInterruptible(task) : ForkJoinTask.adapt(task);
                // Listed first: a submission that throws may already have queued it.
                futures.add(adapted);
                submitWork(adapted.work());
            }
            done = true;
        } finally {
            if (!done) {
                cancelAll(futures);
            }
        }
        return futures;
    }

    /** Cancels what has not ended, and interrupts what runs in an interruptible adapter. */
    private static <T> void cancelAll(List<Future<T>> futures) {
        for (Future<T> future : futures) {
            future.cancel(true);
        }
    }

    // Workers.

    String nextWorkerName() {
        return workerPrefix + ++named;
    }

    /** The lowest index no listed worker has. */
    int freeIndex() {
        int index = 0;
        while (indexTaken(index)) {
            index++;
        }
        return index;
    }

    private boolean indexTaken(int index) {
        for (ForkJoinWorkerThread worker : workers) {
            if (worker.index == index) {
                return true;
            }
        }
        return false;
    }

    /**
     * What the factory or the start throws reaches the caller; a null thread leaves the work. The
     * thread is started past a {@code start} of its own, which a JVM does not call either.
     */
    @Override
    boolean startWorker() {
        ForkJoinWorkerThread worker = factory.newThread(this);
        if (worker == null) {
            return false;
        }
        // A thread the factory hands out again is listed already, and its start throws.
        boolean added = !worker.listed;
        if (added) {
            // Another may have been listed while this one was being made.
            if (indexTaken(worker.index)) {
                worker.index = freeIndex();
            }
            worker.listed = true;
            workers.add(worker);
        }
        boolean done = false;
        try {
            ThreadAccess.threads.startThread(worker);
            done = true;
        } finally {
            if (!done && added) {
                worker.listed = false;
                unlist(worker);
            }
        }
        // A program's factory that ran in a worker about to park may have taken the wake-up meant
        // for that park. A spurious one makes the caller look again.
        if (factory != defaultForkJoinWorkerThreadFactory
                && Thread.currentThread() instanceof ForkJoinWorkerThread parking
                && parking.state.blocked > 0) {
            LockSupport.unpark(parking);
        }
        return true;
    }

    /** By identity: a worker's {@code equals} is the program's. */
    private void unlist(ForkJoinWorkerThread worker) {
        for (int i = workers.size() - 1; i >= 0; i--) {
            if (workers.get(i) == worker) {
                workers.remove(i);
                return;
            }
        }
    }

    @Override
    int size() {
        return workers.size();
    }

    @Override
    void report(Worker worker, Throwable thrown) {
        // A task's: by probe the worker goes on, and a handler's own failure is dropped.
        hand((ForkJoinWorkerThread) worker.thread, thrown, false);
    }

    /** By probe a handler set on the thread itself, even null, stands in place of the pool's. */
    void hand(ForkJoinWorkerThread worker, Throwable thrown, boolean ends) {
        var pools = worker.handlerSet ? null : handler;
        ThreadAccess.threads.dispatchPooled(worker, pools, thrown, ends);
    }

    /** Takes a worker's next entry: its own, else a submission, else another worker's. */
    @Override
    Work next(Worker worker) {
        ForkJoinWorkerThread thread = (ForkJoinWorkerThread) worker.thread;
        TaskQueue own = thread.queue;
        Work work = asyncMode ? own.oldest : own.newest;
        if (work == null) {
            // By probe, a submission a worker takes counts as stolen too.
            work = submissions.oldest != null ? submissions.oldest : forkedByOthers(thread);
            if (work != null) {
                steals++;
            }
        }
        if (work != null) {
            work.queue.remove(work);
        }
        return work;
    }

    /** An entry of {@code task} in a queue of this pool, the worker's own first, or null. */
    Work entryOf(ForkJoinTask<?> task, ForkJoinWorkerThread worker) {
        Work found = entryOf(task, worker.queue);
        if (found == null) {
            found = entryOf(task, submissions);
        }
        for (ForkJoinWorkerThread other : workers) {
            if (found != null) {
                break;
            }
            found = entryOf(task, other.queue);
        }
        return found;
    }

    private static Work entryOf(ForkJoinTask<?> task, TaskQueue queue) {
        Work work = queue.newest;
        while (work != null && !task.isEntry(work)) {
            work = work.older;
        }
        return work;
    }

    Work forkedByOthers(ForkJoinWorkerThread worker) {
        if (queued > submissions.size) {
            for (ForkJoinWorkerThread other : workers) {
                if (other != worker && other.queue.oldest != null) {
                    return other.queue.oldest;
                }
            }
        }
        return null;
    }

    /** A worker's thread is ending. */
    void leave(ForkJoinWorkerThread worker) {
        // What the thread waits for from here on is no worker's wait.
        Completions.poolThread.set(null);
        worker.listed = false;
        unlist(worker);
        active--;
        while (worker.queue.oldest != null) {
            Work work = worker.queue.oldest;
            worker.queue.remove(work);
            submissions.add(work);
        }
        try {
            signal();
        } finally {
            finishIfDone();
        }
    }

    @Override
    boolean saturated() {
        return saturate != null && saturate.test(this);
    }

    public static void managedBlock(ManagedBlocker blocker) throws InterruptedException {
        ForkJoinWorkerThread worker =
                Thread.currentThread() instanceof ForkJoinWorkerThread current ? current : null;
        while (!blocker.isReleasable()) {
            boolean counted = worker != null && worker.listed;
            if (counted) {
                worker.pool.parking(worker.state);
            }
            try {
                if (blocker.block()) {
                    return;
                }
            } finally {
                if (counted) {
                    worker.pool.parked(worker.state);
                }
            }
        }
    }

    // Quiescence.

    /** No work waits, and no worker but {@code asking} and those that wait here is busy. */
    private boolean quiet(Thread asking) {
        if (queued != 0 || starting != 0) {
            return false;
        }
        for (ForkJoinWorkerThread worker : workers) {
            if (worker != asking && !worker.state.idle && !worker.quieting) {
                return false;
            }
        }
        return true;
    }

    @Override
    void becameIdle() {
        quietened();
    }

    @Override
    void noWorkerStarted() {
        finishIfDone();
    }

    /** Readies the threads that wait for quiescence, when it is reached. */
    private void quietened() {
        if (!quiet(null)) {
            return;
        }
        Completions waiting = quiescence;
        if (waiting != null) {
            quiescence = null;
            waiting.fireAll();
        }
        finishIfDone();
    }

    /** Waits for the next quiescence, and returns whether an interrupt came instead. */
    private boolean awaitSignal(boolean timed, long nanos) {
        if (quiescence == null) {
            quiescence = new Completions();
        }
        try {
            quiescence.await(this, timed, nanos);
            return false;
        } catch (InterruptedException e) {
            return true;
        }
    }

    /**
     * Waits from outside the pool for quiescence, and returns false when the time runs out. An
     * interrupt ends the wait when {@code interruptible}; otherwise the status is kept.
     */
    private boolean awaitQuiet(long nanos, boolean interruptible) throws InterruptedException {
        long end = System.nanoTime() + Math.max(0, nanos);
        boolean interrupted = false;
        try {
            while (!quiet(null)) {
                long left = end - System.nanoTime();
                if (left <= 0) {
                    return false;
                }
                interrupted |= Thread.interrupted();
                interrupted |= awaitSignal(true, left);
                if (interrupted && interruptible) {
                    interrupted = false;
                    throw new InterruptedException();
                }
            }
            return true;
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    boolean park(Worker worker) {
        if (keepAliveNanos == 0) {
            return super.park(worker);
        }
        long end = System.nanoTime() + keepAliveNanos;
        while (!worker.woken) {
            long left = end - System.nanoTime();
            if (left <= 0) {
                idle.remove(worker);
                worker.idle = false;
                active++;
                return false;
            }
            idleForkJoinWorker(left);
        }
        return true;
    }

    /**
     * {@code helpQuiesce} in a worker: runs what is queued, one entry at a time, then waits for
     * the other workers. False when a time limit passes first. An interrupt is kept.
     */
    boolean help(ForkJoinWorkerThread worker, boolean timed, long nanos) {
        try {
            return help(worker, timed, nanos, false);
        } catch (InterruptedException e) {
            throw new AssertionError("an uninterruptible wait does not throw", e);
        }
    }

    private boolean help(ForkJoinWorkerThread worker, boolean timed, long nanos,
            boolean interruptible) throws InterruptedException {
        long end = timed ? System.nanoTime() + Math.max(0, nanos) : 0;
        boolean interrupted = false;
        try {
            while (true) {
                interrupted |= Thread.interrupted();
                if (interrupted && interruptible) {
                    interrupted = false;
                    throw new InterruptedException();
                }
                Work work = next(worker.state);
                if (work != null) {
                    run(worker.state, work);
                    continue;
                }
                if (quiet(worker)) {
                    return true;
                }
                long left = timed ? end - System.nanoTime() : 0;
                if (timed && left <= 0) {
                    return false;
                }
                worker.quieting = true;
                try {
                    quietened();
                    if (!quiet(worker)) {
                        interrupted |= awaitSignal(timed, left);
                    }
                } finally {
                    worker.quieting = false;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public boolean awaitQuiescence(long timeout, TimeUnit unit) {
        long nanos = unit.toNanos(timeout);
        if (Thread.currentThread() instanceof ForkJoinWorkerThread worker && worker.pool == this) {
            return help(worker, true, nanos);
        }
        try {
            return awaitQuiet(nanos, false);
        } catch (InterruptedException e) {
            throw new AssertionError("an uninterruptible wait does not throw", e);
        }
    }

    public boolean isQuiescent() {
        return quiet(null);
    }

    // Shutting down.

    @Override
    boolean isCommon() {
        return this == common;
    }

    @Override
    public void shutdown() {
        beginShutdown();
    }

    private void beginShutdown() {
        if (this != common && state == RUNNING) {
            state = SHUTDOWN;
            if (delayed != null) {
                delayed.shutDown(cancelsDelayed);
            }
            finishIfDone();
        }
    }

    /** Cancels the queued tasks and interrupts the workers. The list is always empty. */
    @Override
    public List<Runnable> shutdownNow() {
        stop();
        return new ArrayList<>();
    }

    private void stop() {
        if (this != common && state < STOPPED) {
            state = STOPPED;
            if (delayed != null) {
                delayed.shutDown(true);
            }
            cancelQueued();
            for (ForkJoinWorkerThread worker : new ArrayList<>(workers)) {
                // By probe, the worker that stops its own pool is left alone.
                if (worker == Thread.currentThread()) {
                    continue;
                }
                try {
                    worker.interrupt();
                } catch (Throwable ignored) {
                    // A JVM drops what an override throws, and goes on.
                }
            }
            finishIfDone();
        }
    }

    /** Whether {@code shutdownNow} has been called, or an interrupted {@code close}. */
    boolean stopped() {
        return state >= STOPPED;
    }

    private void cancelQueued() {
        cancel(submissions);
        for (ForkJoinWorkerThread worker : new ArrayList<>(workers)) {
            cancel(worker.queue);
        }
    }

    private static void cancel(TaskQueue queue) {
        Work work;
        while ((work = queue.oldest) != null) {
            queue.remove(work);
            try {
                work.cancel();
            } catch (Throwable ignored) {
                // A JVM drops what a task's own cancel throws, and goes on.
            }
        }
    }

    /**
     * A pool that was shut down ends once it is quiet or stopped: its idle workers are woken to
     * leave, and it has terminated when the last has.
     */
    final void finishIfDone() {
        if (state == RUNNING || state == TERMINATED) {
            return;
        }
        if (state == STOPPED) {
            cancelQueued();
        } else if (!ending && !(queued == 0 && starting == 0 && idle.size() == workers.size()
                && (delayed == null || delayed.size() == 0))) {
            return;
        }
        ending = true;
        Worker worker;
        while ((worker = idle.poll()) != null) {
            wake(worker);
        }
        if (workers.isEmpty() && starting == 0 && state != TERMINATED) {
            state = TERMINATED;
            if (delayed != null) {
                delayed.terminated();
            }
            if (termination != null) {
                termination.fireAll();
            }
        }
    }

    @Override
    public boolean isShutdown() {
        return state != RUNNING;
    }

    /** For {@link DelayedTasks}, which asks the pool itself and not a subclass's override. */
    final boolean isShut() {
        return state != RUNNING;
    }

    @Override
    public boolean isTerminated() {
        return state == TERMINATED;
    }

    public boolean isTerminating() {
        return state != TERMINATED && (state == STOPPED || ending);
    }

    /**
     * The common pool never terminates: for it this waits for quiescence and returns false. An
     * interrupt ends either wait.
     */
    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        long nanos = unit.toNanos(timeout);
        // By probe, a terminated pool and a quiet common pool answer without looking at the
        // interrupt.
        if (state == TERMINATED) {
            return true;
        }
        if (this == common && quiet(null)) {
            return false;
        }
        if (Thread.interrupted()) {
            throw new InterruptedException();
        }
        if (this == common) {
            if (Thread.currentThread() instanceof ForkJoinWorkerThread worker && worker.pool == this) {
                help(worker, true, nanos, true);
            } else {
                awaitQuiet(nanos, true);
            }
            return false;
        }
        return termination().await(this, true, nanos);
    }

    private Completions termination() {
        if (termination == null) {
            termination = new Completions();
        }
        return termination;
    }

    /**
     * Shuts the pool down and waits for its end, as {@code shutdown}, {@code awaitTermination} and
     * {@code shutdownNow} would, but through no method a subclass can override: a JVM calls none.
     * An interrupt stops the pool, and is kept.
     */
    @Override
    public void close() {
        if (this == common || state == TERMINATED) {
            return;
        }
        beginShutdown();
        boolean interrupted = false;
        while (state != TERMINATED) {
            try {
                termination().await(this, false, 0);
            } catch (InterruptedException e) {
                interrupted = true;
                stop();
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    // What a pool reports.

    public ForkJoinWorkerThreadFactory getFactory() {
        return factory;
    }

    public Thread.UncaughtExceptionHandler getUncaughtExceptionHandler() {
        return handler;
    }

    public int getParallelism() {
        return parallelism;
    }

    public int setParallelism(int size) {
        if (size < 1 || size > MAX_THREADS) {
            throw new IllegalArgumentException();
        }
        if (this == common && CommonSettings.PARALLELISM != PoolSettings.ABSENT) {
            throw new UnsupportedOperationException();
        }
        int old = parallelism;
        parallelism = size;
        for (int i = old; i < size; i++) {
            signal();
        }
        return old;
    }

    public boolean getAsyncMode() {
        return asyncMode;
    }

    public int getPoolSize() {
        return workers.size();
    }

    public int getActiveThreadCount() {
        return activeCount();
    }

    private int activeCount() {
        int count = 0;
        for (ForkJoinWorkerThread worker : workers) {
            if (!worker.state.idle) {
                count++;
            }
        }
        return count;
    }

    public int getRunningThreadCount() {
        return runningCount();
    }

    private int runningCount() {
        int count = 0;
        for (ForkJoinWorkerThread worker : workers) {
            if (!worker.state.idle && worker.getState() == Thread.State.RUNNABLE) {
                count++;
            }
        }
        return count;
    }

    int idleCount() {
        return idle.size();
    }

    public long getStealCount() {
        return steals;
    }

    public long getQueuedTaskCount() {
        return queued - submissions.size;
    }

    public int getQueuedSubmissionCount() {
        return submissions.size;
    }

    public boolean hasQueuedSubmissions() {
        return submissions.size > 0;
    }

    protected ForkJoinTask<?> pollSubmission() {
        Work work = submissions.oldest;
        if (work == null) {
            return null;
        }
        submissions.remove(work);
        return work.task();
    }

    protected int drainTasksTo(Collection<? super ForkJoinTask<?>> c) {
        int count = drain(submissions, c);
        for (ForkJoinWorkerThread worker : new ArrayList<>(workers)) {
            count += drain(worker.queue, c);
        }
        return count;
    }

    private static int drain(TaskQueue queue, Collection<? super ForkJoinTask<?>> into) {
        int count = 0;
        Work work;
        while ((work = queue.oldest) != null) {
            queue.remove(work);
            into.add(work.task());
            count++;
        }
        return count;
    }

    @Override
    public String toString() {
        // By probe, no method a subclass can override is asked, but for the hashCode in the name.
        String run = switch (state) {
            case TERMINATED -> "Terminated";
            case STOPPED -> "Terminating";
            case SHUTDOWN -> ending ? "Terminating" : "Shutting down";
            default -> "Running";
        };
        return super.toString() + "[" + run + ", parallelism = " + parallelism
                + ", size = " + workers.size() + ", active = " + activeCount()
                + ", running = " + runningCount() + ", steals = " + steals
                + ", tasks = " + (queued - submissions.size)
                + ", submissions = " + submissions.size + "]";
    }
}
