package java.util.concurrent;

import java.util.ArrayList;
import java.util.function.Consumer;

/**
 * The scheduled tasks of a {@link ForkJoinPool}, and the time limits of its tasks. A pool makes
 * one when it is first asked for either. A task is queued in the pool when its {@link Delayer}
 * finds that it is due.
 */
final class DelayedTasks {
    private final ForkJoinPool pool;
    private final Delayer delayer;

    DelayedTasks(ForkJoinPool pool, Delayer delayer) {
        this.pool = pool;
        this.delayer = delayer;
    }

    /** A task that waits for its time, once or again after each run. */
    abstract static class DelayedTask<T> extends ForkJoinTask.WrappingTask<T> implements ScheduledFuture<T> {
        /** One wait of the task. At its end it queues the task. */
        private final class Due implements Runnable {
            private Delayer.Timeout timeout;

            @Override
            public void run() {
                waits.remove(this);
                tasks.enable(DelayedTask.this);
            }

            DelayedTask<T> task() {
                return DelayedTask.this;
            }
        }

        private final transient DelayedTasks tasks;
        /** Between two runs, or zero for a task that runs once. */
        private final long period;
        /** Whether the period begins when the run before was due, rather than when it ended. */
        private final boolean even;
        private long due;
        /**
         * The waits that go on. There is one at most, unless the program forks a periodic task
         * itself: that run begins another wait when it ends.
         */
        private final transient ArrayList<Due> waits = new ArrayList<>(1);

        /** The delay and the period are in nanoseconds. */
        DelayedTask(DelayedTasks tasks, long delay, long period, boolean even) {
            super(true, null);
            this.tasks = tasks;
            this.period = period;
            this.even = even;
            this.due = Delayer.time(delay);
        }

        /** A periodic task has not ended after a run, unless it was cancelled there. */
        @Override
        boolean endsAfterRun() {
            if (period == 0) {
                return true;
            }
            if (!isDone()) {
                due = even ? due + period : Delayer.time(period);
                tasks.start(this);
            }
            return false;
        }

        private void await(Delayer delayer) {
            Due wait = new Due();
            waits.add(wait);
            wait.timeout = delayer.at(due, wait);
        }

        /** Gives up the waits of a task that was cancelled or completed before its time. */
        @Override
        void ended() {
            while (!waits.isEmpty()) {
                tasks.drop(waits.removeLast().timeout);
            }
        }

        @Override
        public long getDelay(TimeUnit unit) {
            return unit.convert(due - System.nanoTime(), TimeUnit.NANOSECONDS);
        }

        @Override
        public int compareTo(Delayed other) {
            if (other == this) {
                return 0;
            }
            if (other instanceof DelayedTask<?> task) {
                return Long.signum(due - task.due);
            }
            return Long.compare(getDelay(TimeUnit.NANOSECONDS), other.getDelay(TimeUnit.NANOSECONDS));
        }
    }

    /** Runs a {@code Callable} once. */
    static final class DelayedCall<T> extends DelayedTask<T> {
        private final Callable<T> callable;

        DelayedCall(DelayedTasks tasks, Callable<T> callable, long delay) {
            super(tasks, delay, 0, false);
            this.callable = callable;
        }

        @Override
        T call(T preset) throws Exception {
            return callable.call();
        }

        @Override
        Object wrapped() {
            return callable;
        }
    }

    /** Runs a {@code Runnable}, once or again and again. */
    static final class DelayedAction extends DelayedTask<Void> {
        private final Runnable command;

        DelayedAction(DelayedTasks tasks, Runnable command, long delay, long period, boolean even) {
            super(tasks, delay, period, even);
            this.command = command;
        }

        @Override
        Void call(Void preset) {
            command.run();
            return null;
        }

        @Override
        Object wrapped() {
            return command;
        }
    }

    /** A task with a time limit. */
    static final class TimedTask<T> extends ForkJoinTask.CallableTask<T> {
        /** What happens at the limit. By probe it runs on the delayer's thread. */
        private final class Late implements Runnable {
            /** An action that throws leaves the task alone; after any other, the task is interrupted. */
            @Override
            public void run() {
                if (action == null) {
                    cancel(true);
                } else {
                    action.accept(TimedTask.this);
                    interruptRun();
                }
            }
        }

        private final transient DelayedTasks tasks;
        private final transient Consumer<? super ForkJoinTask<T>> action;
        private transient Delayer.Timeout limit;

        TimedTask(DelayedTasks tasks, Callable<T> callable, Consumer<? super ForkJoinTask<T>> action) {
            super(callable, true, false);
            this.tasks = tasks;
            this.action = action;
        }

        @Override
        void ended() {
            if (limit != null) {
                tasks.drop(limit);
            }
        }
    }

    // Starting.

    /** Has a task wait for its time. One that is due is queued at once. */
    void start(DelayedTask<?> task) {
        if (pool.isShut()) {
            task.cancel(false);
        } else if (task.due - System.nanoTime() <= 0) {
            enable(task);
        } else {
            task.await(delayer);
        }
    }

    /**
     * Queues a task that is due. "Fail to execute (eventually reporting cancellation) when
     * encountering resource exhaustion": so ends a task that no thread can be made for.
     */
    private void enable(DelayedTask<?> task) {
        Work work = task.work();
        try {
            pool.push(work, pool.submissions);
        } catch (Throwable thrown) {
            // The thread factory threw. A thread the pool has already will take the task.
        }
        if (work.queue != null && pool.size() + pool.starting == 0) {
            pool.submissions.remove(work);
            task.cancel(false);
            pool.finishIfDone();
        }
    }

    /** Sets the limit of a task that has been queued. */
    void limit(TimedTask<?> task, long time) {
        if (!task.isDone()) {
            task.limit = delayer.at(time, task.new Late());
        }
    }

    // Ending.

    private void drop(Delayer.Timeout timeout) {
        if (delayer.cancel(timeout)) {
            pool.finishIfDone();
        }
    }

    /** How many tasks and limits wait for their time. */
    int size() {
        return delayer.size();
    }

    /**
     * What a shutdown does to them: a periodic task is cancelled, and with {@code all} every task
     * is, and no limit holds any more.
     */
    void shutDown(boolean all) {
        for (Delayer.Timeout timeout : delayer.waiting()) {
            if (timeout.action instanceof DelayedTask<?>.Due due) {
                if (all || due.task().period != 0) {
                    due.task().cancel(false);
                }
            } else if (all) {
                delayer.cancel(timeout);
            }
        }
    }

    void terminated() {
        delayer.end();
    }
}
