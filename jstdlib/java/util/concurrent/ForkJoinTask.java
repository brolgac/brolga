package java.util.concurrent;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * A task of a {@link ForkJoinPool}.
 *
 * <p>A worker that joins a task still queued in its pool takes that one task out and runs it on
 * its own stack: the frame below waits for it anyway. Every other wait parks, and the pool may
 * ready another worker. A task's state leaves {@code RUNNING} before its waiting threads are
 * readied.
 */
public abstract class ForkJoinTask<V> implements Future<V>, Serializable {
    private State status = State.RUNNING;
    /** Of a task in state {@code FAILED}. */
    private Throwable failure;
    /** Made by the first thread that waits, and let go when the task ends. */
    private transient Completions waiters;
    // Each hand-over to a queue makes an entry. An unfinished task links to its queued entries,
    // for a join to find. A finished one links to none, since an entry leads to its pool, which
    // the task must not keep alive; it only counts them.

    /** The newest of the entries the task links to. */
    private transient Queued entries;
    /** The entries that are queued and not linked to. */
    private transient int unlinked;
    private short tag;

    public ForkJoinTask() {
    }

    public abstract V getRawResult();

    protected abstract void setRawResult(V value);

    protected abstract boolean exec();

    // Running and ending.

    private static final class Queued extends Work {
        private final ForkJoinTask<?> task;

        private boolean linked;
        /** The linked entries of the task added before and after this one. */
        private Queued before;
        private Queued after;

        Queued(ForkJoinTask<?> task) {
            this.task = task;
        }

        @Override
        void entered() {
            if (task.status != State.RUNNING) {
                task.unlinked++;
                return;
            }
            linked = true;
            before = task.entries;
            if (before != null) {
                before.after = this;
            }
            task.entries = this;
        }

        @Override
        void left() {
            if (!linked) {
                task.unlinked--;
                return;
            }
            linked = false;
            if (after == null) {
                task.entries = before;
            } else {
                after.before = before;
            }
            if (before != null) {
                before.after = after;
            }
            before = null;
            after = null;
        }

        @Override
        void run() {
            task.perform();
        }

        @Override
        void cancel() {
            task.cancel(false);
        }

        @Override
        ForkJoinTask<?> task() {
            return task;
        }
    }

    /** Whether {@code work} is an entry of this task. */
    final boolean isEntry(Work work) {
        return work instanceof Queued entry && entry.task == this;
    }

    private void unlinkEntries() {
        while (entries != null) {
            Queued entry = entries;
            entries = entry.before;
            entry.linked = false;
            entry.before = null;
            entry.after = null;
            unlinked++;
        }
    }

    /** The task of an entry that stands for one; null for a plain {@code Runnable}'s. */
    static ForkJoinTask<?> taskOf(Work work) {
        return work instanceof Queued entry ? entry.task : null;
    }

    /** A new entry for a queue. A task may be in several, of one pool or of more. */
    final Work work() {
        return new Queued(this);
    }

    /** Calls {@code exec} unless the task is done, and records how it ended. */
    private void perform() {
        if (status != State.RUNNING) {
            return;
        }
        boolean completed;
        try {
            completed = exec();
        } catch (Throwable thrown) {
            if (end(State.FAILED, thrown) && this instanceof CountedCompleter<?> completer) {
                completer.relay(thrown);
            }
            return;
        }
        if (completed) {
            end(State.SUCCESS, null);
        }
    }

    /**
     * Ends a task that is still running and readies its waiters; false, with nothing done, for one
     * that is done.
     */
    private boolean end(State to, Throwable thrown) {
        if (status != State.RUNNING) {
            return false;
        }
        failure = thrown;
        status = to;
        unlinkEntries();
        Completions waiting = waiters;
        if (waiting != null) {
            waiters = null;
            waiting.fireAll();
        }
        ended();
        return true;
    }

    /** Called once, when the task has ended in whatever way. */
    void ended() {
    }

    /** Fails {@code task} if it still runs, with nothing passed on from it. */
    static boolean failAlone(ForkJoinTask<?> task, Throwable thrown) {
        return task.end(State.FAILED, thrown);
    }

    private Completions waiters() {
        if (waiters == null) {
            waiters = new Completions();
        }
        return waiters;
    }

    /** On a worker, runs this task here if it still waits in a queue of the worker's pool. */
    final void runIfQueued() {
        if ((entries != null || unlinked > 0)
                && Thread.currentThread() instanceof ForkJoinWorkerThread worker) {
            Work found = entries;
            while (found != null && found.queue.pool != worker.pool) {
                found = ((Queued) found).before;
            }
            // Entries from before the task last finished are only found in the queues.
            if (found == null && unlinked > 0) {
                found = worker.pool.entryOf(this, worker);
            }
            if (found != null) {
                found.queue.remove(found);
                perform();
            }
        }
    }

    // Fork, join and invoke.

    public final ForkJoinTask<V> fork() {
        if (Thread.currentThread() instanceof ForkJoinWorkerThread worker) {
            worker.pool.push(work(), worker.queue);
        } else {
            ForkJoinPool common = ForkJoinPool.commonPool();
            common.push(work(), common.submissions);
        }
        return this;
    }

    public final V join() {
        quietlyJoin();
        return report();
    }

    public final V invoke() {
        quietlyInvoke();
        return report();
    }

    public final void quietlyJoin() {
        if (status == State.RUNNING) {
            runIfQueued();
            awaitDone();
        }
    }

    public final void quietlyInvoke() {
        // By probe, the entries of a task invoked here stay where they are.
        perform();
        awaitDone();
    }

    /**
     * Waits with no time limit. A {@link CountedCompleter} first runs here what would end it. It is
     * found by a type test, so that a program without one links no more for it.
     */
    private void awaitDone() {
        if (this instanceof CountedCompleter<?> completer) {
            completer.helpComplete(Integer.MAX_VALUE);
        }
        if (status == State.RUNNING) {
            waiters().awaitUninterruptibly(this);
        }
    }

    /** What {@code join} and {@code invoke} give for a task that is done. */
    private V report() {
        if (status == State.CANCELLED) {
            throw new CancellationException();
        }
        if (status == State.FAILED) {
            throw ForkJoinTask.<RuntimeException>unchecked(failure);
        }
        return getRawResult();
    }

    /** Throws {@code thrown} as it is, checked or not. It never returns. */
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> RuntimeException unchecked(Throwable thrown) throws T {
        throw (T) thrown;
    }

    /** A task already done is not waited for, so an interrupt does not stop its {@code get}. */
    @Override
    public final V get() throws InterruptedException, ExecutionException {
        if (status == State.RUNNING) {
            if (Thread.interrupted()) {
                throw new InterruptedException();
            }
            runIfQueued();
            if (this instanceof CountedCompleter<?> completer) {
                completer.helpComplete(Integer.MAX_VALUE);
            }
            if (status == State.RUNNING) {
                waiters().await(this, false, 0);
            }
        }
        return outcome();
    }

    /** A wait with a limit runs nothing here, since it could not keep the limit. */
    @Override
    public final V get(long timeout, TimeUnit unit)
            throws InterruptedException, ExecutionException, TimeoutException {
        if (!quietlyJoin(timeout, unit)) {
            throw new TimeoutException();
        }
        return outcome();
    }

    private V outcome() throws ExecutionException {
        if (status == State.CANCELLED) {
            throw new CancellationException();
        }
        if (status == State.FAILED) {
            throw new ExecutionException(failure);
        }
        return getRawResult();
    }

    public final boolean quietlyJoin(long timeout, TimeUnit unit) throws InterruptedException {
        long nanos = unit.toNanos(timeout);
        if (status == State.RUNNING) {
            waiters().await(this, true, nanos);
        }
        return status != State.RUNNING;
    }

    public final boolean quietlyJoinUninterruptibly(long timeout, TimeUnit unit) {
        long end = System.nanoTime() + Math.max(0, unit.toNanos(timeout));
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    return quietlyJoin(end - System.nanoTime(), TimeUnit.NANOSECONDS);
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // invokeAll.

    /** By probe, a null stops both from starting, and only {@code t1}'s failure cancels. */
    public static void invokeAll(ForkJoinTask<?> t1, ForkJoinTask<?> t2) {
        Objects.requireNonNull(t1);
        Objects.requireNonNull(t2);
        t2.fork();
        t1.quietlyInvoke();
        if (t1.isCompletedAbnormally()) {
            t2.cancel(false);
            t1.report();
        }
        t2.quietlyJoin();
        if (t2.isCompletedAbnormally()) {
            t2.report();
        }
    }

    /**
     * By probe, forks from the last to the second, runs the first and joins in order. A null or a
     * task that ended abnormally cancels all but the first, done or not, and is thrown.
     */
    public static void invokeAll(ForkJoinTask<?>... tasks) {
        if (tasks.length == 0) {
            return;
        }
        int next = tasks.length - 1;
        while (next > 0 && tasks[next] != null) {
            tasks[next--].fork();
        }
        if (tasks[next] == null) {
            cancelAllButFirst(tasks);
            throw new NullPointerException();
        }
        ForkJoinTask<?> last = tasks[0];
        last.quietlyInvoke();
        for (int i = 1; i < tasks.length && !last.isCompletedAbnormally(); i++) {
            last = tasks[i];
            last.quietlyJoin();
        }
        if (last.isCompletedAbnormally()) {
            cancelAllButFirst(tasks);
            last.report();
        }
    }

    /** What a task's own {@code cancel} throws reaches the caller, and ends the cancelling. */
    private static void cancelAllButFirst(ForkJoinTask<?>[] tasks) {
        for (int i = 1; i < tasks.length; i++) {
            if (tasks[i] != null) {
                tasks[i].cancel(false);
            }
        }
    }

    public static <T extends ForkJoinTask<?>> Collection<T> invokeAll(Collection<T> tasks) {
        invokeAll(tasks.toArray(new ForkJoinTask<?>[0]));
        return tasks;
    }

    // State, and completing by hand.

    /** A plain task is not interrupted; the adapters that are say so themselves. */
    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
        end(State.CANCELLED, null);
        return status == State.CANCELLED;
    }

    @Override
    public final boolean isDone() {
        return status != State.RUNNING;
    }

    @Override
    public final boolean isCancelled() {
        return status == State.CANCELLED;
    }

    public final boolean isCompletedAbnormally() {
        return status == State.FAILED || status == State.CANCELLED;
    }

    public final boolean isCompletedNormally() {
        return status == State.SUCCESS;
    }

    @Override
    public State state() {
        return status;
    }

    @Override
    public V resultNow() {
        return switch (status) {
            case SUCCESS -> getRawResult();
            case FAILED -> throw new IllegalStateException("Task completed with exception");
            case CANCELLED -> throw new IllegalStateException("Task was cancelled");
            case RUNNING -> throw new IllegalStateException("Task has not completed");
        };
    }

    @Override
    public Throwable exceptionNow() {
        if (status != State.FAILED) {
            throw new IllegalStateException();
        }
        return failure;
    }

    public final Throwable getException() {
        return status == State.CANCELLED ? new CancellationException() : failure;
    }

    public void completeExceptionally(Throwable ex) {
        Throwable thrown =
                ex instanceof RuntimeException || ex instanceof Error ? ex : new RuntimeException(ex);
        if (end(State.FAILED, thrown) && this instanceof CountedCompleter<?> completer) {
            completer.relay(thrown);
        }
    }

    /** Also replaces the result of a task that completed normally. */
    public void complete(V value) {
        if (isCompletedAbnormally()) {
            return;
        }
        try {
            setRawResult(value);
        } catch (Throwable thrown) {
            end(State.FAILED, thrown);
            return;
        }
        end(State.SUCCESS, null);
    }

    public final void quietlyComplete() {
        end(State.SUCCESS, null);
    }

    public void reinitialize() {
        status = State.RUNNING;
        failure = null;
        tag = 0;
    }

    public final short getForkJoinTaskTag() {
        return tag;
    }

    public final short setForkJoinTaskTag(short newValue) {
        short old = tag;
        tag = newValue;
        return old;
    }

    public final boolean compareAndSetForkJoinTaskTag(short expect, short update) {
        if (tag != expect) {
            return false;
        }
        tag = update;
        return true;
    }

    // The running thread's pool and queue.

    public static ForkJoinPool getPool() {
        return Thread.currentThread() instanceof ForkJoinWorkerThread worker ? worker.pool : null;
    }

    public static boolean inForkJoinPool() {
        return Thread.currentThread() instanceof ForkJoinWorkerThread;
    }

    /**
     * Where the running thread's forks wait: a worker's own queue, else the common pool's outside
     * submissions. Null outside a worker while there is no common pool.
     */
    private static TaskQueue localQueue() {
        if (Thread.currentThread() instanceof ForkJoinWorkerThread worker) {
            return worker.queue;
        }
        ForkJoinPool common = ForkJoinPool.common;
        return common == null ? null : common.submissions;
    }

    public boolean tryUnfork() {
        TaskQueue queue = localQueue();
        if (queue == null || !(queue.newest instanceof Queued entry) || entry.task != this) {
            return false;
        }
        queue.remove(entry);
        return true;
    }

    public static void helpQuiesce() {
        if (Thread.currentThread() instanceof ForkJoinWorkerThread worker) {
            worker.pool.help(worker, false, 0);
        } else if (ForkJoinPool.common != null) {
            ForkJoinPool.common.awaitQuiescence(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
        }
    }

    public static int getQueuedTaskCount() {
        TaskQueue queue = localQueue();
        return queue == null ? 0 : queue.size;
    }

    public static int getSurplusQueuedTaskCount() {
        return Thread.currentThread() instanceof ForkJoinWorkerThread worker
                ? worker.queue.size - worker.pool.idleCount() : 0;
    }

    /** The entry of the running thread's queue that it would take next. */
    private static Work nextLocal() {
        TaskQueue queue = localQueue();
        if (queue == null) {
            return null;
        }
        boolean fifo = Thread.currentThread() instanceof ForkJoinWorkerThread worker
                && worker.pool.asyncMode;
        return fifo ? queue.oldest : queue.newest;
    }

    private static ForkJoinTask<?> take(Work work) {
        if (work == null) {
            return null;
        }
        work.queue.remove(work);
        return work.task();
    }

    protected static ForkJoinTask<?> peekNextLocalTask() {
        Work next = nextLocal();
        return next == null ? null : next.task();
    }

    protected static ForkJoinTask<?> pollNextLocalTask() {
        return take(nextLocal());
    }

    protected static ForkJoinTask<?> pollTask() {
        if (!(Thread.currentThread() instanceof ForkJoinWorkerThread worker)) {
            return null;
        }
        Work next = nextLocal();
        return take(next != null ? next : worker.pool.forkedByOthers(worker));
    }

    protected static ForkJoinTask<?> pollSubmission() {
        return Thread.currentThread() instanceof ForkJoinWorkerThread worker
                ? take(worker.pool.submissions.oldest) : null;
    }

    // Adapters.

    public static ForkJoinTask<?> adapt(Runnable runnable) {
        return new RunnableTask<>(runnable, null, false);
    }

    public static <T> ForkJoinTask<T> adapt(Runnable runnable, T result) {
        return new RunnableTask<>(runnable, result, false);
    }

    public static <T> ForkJoinTask<T> adapt(Callable<? extends T> callable) {
        return new CallableTask<>(callable, false, true);
    }

    public static <T> ForkJoinTask<T> adaptInterruptible(Callable<? extends T> callable) {
        return new CallableTask<>(callable, true, false);
    }

    public static <T> ForkJoinTask<T> adaptInterruptible(Runnable runnable, T result) {
        return new RunnableTask<>(runnable, result, true);
    }

    public static ForkJoinTask<?> adaptInterruptible(Runnable runnable) {
        return new RunnableTask<>(runnable, null, true);
    }

    /**
     * A task that runs a {@code Callable} or {@code Runnable}. It is a {@code RunnableFuture}, so
     * the methods of {@link AbstractExecutorService} can use it.
     */
    abstract static class WrappingTask<T> extends ForkJoinTask<T> implements RunnableFuture<T> {
        private final boolean interruptible;
        /** The thread inside {@code exec} of an interruptible adapter. */
        private transient Thread interruptTarget;
        private T result;

        WrappingTask(boolean interruptible, T result) {
            this.interruptible = interruptible;
            this.result = result;
        }

        /** Runs the wrapped object, and returns the result to set, given the one there is. */
        abstract T call(T preset) throws Exception;

        abstract Object wrapped();

        /** What a checked exception of the wrapped object becomes. */
        Throwable checked(Exception thrown) {
            return thrown;
        }

        @Override
        public final T getRawResult() {
            return result;
        }

        @Override
        protected final void setRawResult(T value) {
            result = value;
        }

        @Override
        protected final boolean exec() {
            if (interruptible) {
                // By probe, an interrupt set before the run is cleared.
                Thread.interrupted();
                interruptTarget = Thread.currentThread();
                // By probe, a worker of a stopped pool cancels such a task, which interrupts it.
                if (interruptTarget instanceof ForkJoinWorkerThread worker && worker.pool.stopped()) {
                    cancel(true);
                    interruptTarget = null;
                    return false;
                }
            }
            try {
                result = call(result);
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw ForkJoinTask.<RuntimeException>unchecked(checked(e));
            } finally {
                interruptTarget = null;
            }
            return endsAfterRun();
        }

        /** Whether a run that threw nothing completes the task. */
        boolean endsAfterRun() {
            return true;
        }

        /** Interrupts the thread that runs the task, if one does. */
        final void interruptRun() {
            interrupt(interruptTarget);
        }

        private static void interrupt(Thread running) {
            if (running != null) {
                try {
                    running.interrupt();
                } catch (Throwable ignored) {
                    // cancel is documented not to throw.
                }
            }
        }

        /** By probe, only the call that cancels interrupts, and it drops what that throws. */
        @Override
        public final boolean cancel(boolean mayInterruptIfRunning) {
            Thread running = interruptTarget;
            boolean first = !isDone();
            boolean cancelled = super.cancel(mayInterruptIfRunning);
            if (first && cancelled && mayInterruptIfRunning) {
                interrupt(running);
            }
            return cancelled;
        }

        @Override
        public final void run() {
            quietlyInvoke();
        }

        @Override
        public String toString() {
            return super.toString() + "[Wrapped task = " + wrapped() + "]";
        }
    }

    private static final class RunnableTask<T> extends WrappingTask<T> {
        private final Runnable runnable;

        RunnableTask(Runnable runnable, T result, boolean interruptible) {
            super(interruptible, result);
            this.runnable = Objects.requireNonNull(runnable);
        }

        @Override
        T call(T preset) {
            runnable.run();
            return preset;
        }

        @Override
        Object wrapped() {
            return runnable;
        }
    }

    static class CallableTask<T> extends WrappingTask<T> {
        private final Callable<? extends T> callable;
        private final boolean wraps;

        CallableTask(Callable<? extends T> callable, boolean interruptible, boolean wraps) {
            super(interruptible, null);
            this.callable = Objects.requireNonNull(callable);
            this.wraps = wraps;
        }

        @Override
        T call(T preset) throws Exception {
            return callable.call();
        }

        @Override
        Object wrapped() {
            return callable;
        }

        @Override
        Throwable checked(Exception thrown) {
            return wraps ? new RuntimeException(thrown) : thrown;
        }
    }

    /**
     * One task of a pool's {@code invokeAny}. It tells of its end when it has run or is cancelled;
     * completing it some other way tells nothing, by probe. A failed call still completes the
     * task, and an {@code Error} fails it and counts as a cancelled one.
     */
    static final class AnyTask<T> extends ForkJoinTask<Void> implements RunnableFuture<Void> {
        private final Callable<T> callable;
        private final AbstractExecutorService.Ended<T> ended;
        /** The latest call and what it gave; cancelling it interrupts the thread that runs it. */
        private FutureTask<T> latest;

        AnyTask(Callable<T> callable, AbstractExecutorService.Ended<T> ended) {
            this.callable = callable;
            this.ended = ended;
        }

        @Override
        public Void getRawResult() {
            return null;
        }

        @Override
        protected void setRawResult(Void value) {
        }

        @Override
        protected boolean exec() {
            if (ended.won) {
                return true;
            }
            Thread.interrupted();
            FutureTask<T> call = new FutureTask<>(callable);
            latest = call;
            call.run();
            Error error = call.state() == Future.State.FAILED
                    && call.exceptionNow() instanceof Error thrown ? thrown : null;
            if (call.state() == Future.State.SUCCESS) {
                ended.won = true;
            }
            // A task run twice at once tells of the first run to end.
            if (!isDone()) {
                ended.add(error == null ? call : unrun());
            }
            if (error != null) {
                throw error;
            }
            return true;
        }

        /** A future that reads as cancelled. */
        private FutureTask<T> unrun() {
            FutureTask<T> future = new FutureTask<>(callable);
            future.cancel(false);
            return future;
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            boolean cancelled = super.cancel(mayInterruptIfRunning);
            if (cancelled) {
                if (latest != null) {
                    try {
                        latest.cancel(mayInterruptIfRunning);
                    } catch (Throwable ignored) {
                        // By probe, what a worker's interrupt throws is dropped.
                    }
                }
                ended.add(unrun());
            }
            return cancelled;
        }

        @Override
        public void run() {
            quietlyInvoke();
        }
    }
}
