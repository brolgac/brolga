package java.util.concurrent;

import java.util.ArrayDeque;

/**
 * A task that completes when the pending actions counted for it are done, and then tells its
 * completer. All threads take turns on one OS thread and no method here waits between reading a
 * pending count and writing it, so the count needs no atomics.
 */
public abstract class CountedCompleter<T> extends ForkJoinTask<T> {
    private final CountedCompleter<?> completer;
    private int pending;

    protected CountedCompleter(CountedCompleter<?> completer, int initialPendingCount) {
        this.completer = completer;
        this.pending = initialPendingCount;
    }

    protected CountedCompleter(CountedCompleter<?> completer) {
        this(completer, 0);
    }

    protected CountedCompleter() {
        this(null, 0);
    }

    public abstract void compute();

    public void onCompletion(CountedCompleter<?> caller) {
    }

    public boolean onExceptionalCompletion(Throwable ex, CountedCompleter<?> caller) {
        return true;
    }

    /** By probe it returns false whatever {@code compute} did: completing is by the methods. */
    @Override
    protected final boolean exec() {
        compute();
        return false;
    }

    @Override
    public T getRawResult() {
        return null;
    }

    @Override
    protected void setRawResult(T t) {
    }

    // The completer and the pending count.

    public final CountedCompleter<?> getCompleter() {
        return completer;
    }

    public final int getPendingCount() {
        return pending;
    }

    public final void setPendingCount(int count) {
        pending = count;
    }

    public final void addToPendingCount(int delta) {
        pending += delta;
    }

    public final boolean compareAndSetPendingCount(int expected, int count) {
        if (pending != expected) {
            return false;
        }
        pending = count;
        return true;
    }

    public final int decrementPendingCountUnlessZero() {
        int before = pending;
        if (before != 0) {
            pending = before - 1;
        }
        return before;
    }

    public final CountedCompleter<?> getRoot() {
        CountedCompleter<?> task = this;
        while (task.completer != null) {
            task = task.completer;
        }
        return task;
    }

    // Completing.

    public final void tryComplete() {
        countDown(true);
    }

    public final void propagateCompletion() {
        countDown(false);
    }

    /**
     * Goes up from this task past each one with nothing pending, and takes one from the first that
     * has. Past the last completer, the root is complete.
     */
    private void countDown(boolean tell) {
        CountedCompleter<?> task = this;
        CountedCompleter<?> caller = this;
        while (task.pending == 0) {
            if (tell) {
                task.onCompletion(caller);
            }
            caller = task;
            task = task.completer;
            if (task == null) {
                caller.quietlyComplete();
                return;
            }
        }
        task.pending--;
    }

    /** By probe, a task that is done is told again, and so is its completer. */
    @Override
    public void complete(T rawResult) {
        setRawResult(rawResult);
        onCompletion(this);
        quietlyComplete();
        if (completer != null) {
            completer.tryComplete();
        }
    }

    public final CountedCompleter<?> firstComplete() {
        if (pending == 0) {
            return this;
        }
        pending--;
        return null;
    }

    public final CountedCompleter<?> nextComplete() {
        if (completer == null) {
            quietlyComplete();
            return null;
        }
        return completer.firstComplete();
    }

    public final void quietlyCompleteRoot() {
        getRoot().quietlyComplete();
    }

    // Helping.

    /**
     * Runs, on this stack, queued tasks that have this one up their chain of completers, the newest
     * first. It runs no other task. A task that waits for what this thread does afterwards hangs,
     * as on the JVM. By probe, a thread that is no worker helps in the common pool alone.
     *
     * <p>The newest entry of the thread's queue is looked at first. The queues are searched only
     * when it is not such a task, and what one search finds is kept, so that unrelated entries are
     * not passed again for each task.
     */
    public final void helpComplete(int maxTasks) {
        ForkJoinPool pool = ForkJoinPool.common;
        TaskQueue own = null;
        if (Thread.currentThread() instanceof ForkJoinWorkerThread worker) {
            pool = worker.pool;
            own = worker.queue;
        }
        // This task or the one below it run last, where a walk up a chain of completers may end.
        CountedCompleter<?> known = this;
        ArrayDeque<Work> found = null;
        for (int left = maxTasks; left > 0 && !isDone(); left--) {
            if (pool == null) {
                pool = ForkJoinPool.common;
                if (pool == null) {
                    return;
                }
            }
            TaskQueue first = own != null ? own : pool.submissions;
            Work work = first.newest;
            if (work == null || !isBelow(work, known)) {
                work = found == null ? null : stillQueued(found);
                if (work == null) {
                    found = queuedBelow(pool, first, known, left);
                    work = found.poll();
                    if (work == null) {
                        return;
                    }
                }
            }
            known = (CountedCompleter<?>) ForkJoinTask.taskOf(work);
            work.queue.remove(work);
            work.run();
        }
    }

    /**
     * By probe, a failure goes up by each completer's hook, not by its
     * {@code completeExceptionally}, and ends at one that is already done.
     */
    final void relay(Throwable failed) {
        CountedCompleter<?> task = this;
        CountedCompleter<?> caller = this;
        while (task.onExceptionalCompletion(failed, caller)) {
            caller = task;
            task = task.completer;
            if (task == null || !failAlone(task, failed)) {
                return;
            }
        }
    }

    /** The first of {@code found} that no one has taken or ended since, or null. */
    private static Work stillQueued(ArrayDeque<Work> found) {
        Work work = found.poll();
        while (work != null && (work.queue == null || ForkJoinTask.taskOf(work).isDone())) {
            work = found.poll();
        }
        return work;
    }

    /**
     * Up to {@code limit} queued entries of tasks below this one: those of {@code first}, then of
     * the submissions, then of the other workers, each newest first.
     */
    private ArrayDeque<Work> queuedBelow(ForkJoinPool pool, TaskQueue first,
            CountedCompleter<?> known, int limit) {
        var found = new ArrayDeque<Work>();
        addBelow(found, first, known, limit);
        if (first != pool.submissions) {
            addBelow(found, pool.submissions, known, limit);
        }
        for (int i = 0; i < pool.workers.size(); i++) {
            TaskQueue queue = pool.workers.get(i).queue;
            if (queue != first) {
                addBelow(found, queue, known, limit);
            }
        }
        return found;
    }

    private void addBelow(ArrayDeque<Work> found, TaskQueue queue, CountedCompleter<?> known,
            int limit) {
        for (Work work = queue.newest; work != null && found.size() < limit; work = work.older) {
            if (isBelow(work, known)) {
                found.add(work);
            }
        }
    }

    /** Whether {@code work} is of a running task that has this one up its chain of completers. */
    private boolean isBelow(Work work, CountedCompleter<?> known) {
        if (ForkJoinTask.taskOf(work) instanceof CountedCompleter<?> task && !task.isDone()) {
            for (CountedCompleter<?> up = task.completer; up != null; up = up.completer) {
                if (up == this || up == known) {
                    return true;
                }
            }
        }
        return false;
    }
}
