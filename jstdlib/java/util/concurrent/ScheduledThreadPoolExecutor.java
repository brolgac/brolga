package java.util.concurrent;

import java.util.List;
import java.util.Objects;

/**
 * A pool that runs a task once its delay has passed. Its work queue is a {@link DelayQueue}, so a
 * thread with no task waits there until the next one is due, and {@link ThreadPoolExecutor} does
 * the rest. Every task is queued, also one without a delay, and a thread is started for it while
 * the pool has fewer than the core size.
 *
 * <p>{@code execute} and {@code submit} call {@code schedule} of this object, and a cancelled task
 * leaves the queue through {@code remove(Runnable)}, both as by probe. The methods that schedule
 * call {@code decorateTask}, as documented. What that returns is the task: it is queued, handed to
 * the program and queued again after a periodic run.
 */
public class ScheduledThreadPoolExecutor extends ThreadPoolExecutor implements ScheduledExecutorService {
    /** By probe, an idle thread above the core size waits this long. */
    private static final long KEEP_ALIVE_MILLIS = 10;

    /** A task and the {@code nanoTime} it is due at. */
    private final class Task<V> extends FutureTask<V>
            implements RunnableScheduledFuture<V>, OrderedElements.Placed {
        private final long number = made++;
        /** Between two runs, or zero for a task that runs once. */
        private final long period;
        /** Whether the period begins when the run before was due, rather than when it ended. */
        private final boolean even;
        private long due;
        /** What {@code decorateTask} made of this one. */
        private RunnableScheduledFuture<V> queued = this;
        /** From when it is queued until it runs or the pool takes it out. */
        private boolean waiting;
        private int slot;

        Task(Callable<V> callable, long delay) {
            super(callable);
            this.period = 0;
            this.even = false;
            this.due = after(delay);
        }

        Task(Runnable command, long delay, long period, boolean even) {
            super(command, null);
            this.period = period;
            this.even = even;
            this.due = after(delay);
        }

        @Override
        public int slot() {
            return slot;
        }

        @Override
        public void movedTo(int slot) {
            this.slot = slot;
        }

        @Override
        public boolean isPeriodic() {
            return period != 0;
        }

        @Override
        public long getDelay(TimeUnit unit) {
            return unit.convert(due - System.nanoTime(), TimeUnit.NANOSECONDS);
        }

        /** "Tasks scheduled for exactly the same execution time are enabled in" the order they were made. */
        @Override
        public int compareTo(Delayed other) {
            if (other == this) {
                return 0;
            }
            if (other instanceof Task<?> task) {
                int sooner = Long.signum(due - task.due);
                return sooner != 0 ? sooner : Long.compare(number, task.number);
            }
            return Long.compare(getDelay(TimeUnit.NANOSECONDS), other.getDelay(TimeUnit.NANOSECONDS));
        }

        /** By probe, a cancelled task leaves through {@code remove}, also a subclass's override of it. */
        @Override
        protected void done() {
            if (removeOnCancel && waiting && isCancelled() && remove(queued)) {
                waiting = false;
            }
        }

        @Override
        public void run() {
            waiting = false;
            if (!mayRun(this)) {
                cancel(false);
            } else if (period == 0) {
                super.run();
            } else if (runAndReset()) {
                due = even ? due + period : after(period);
                if (mayRun(queued)) {
                    letWait(this);
                } else {
                    queued.cancel(false);
                }
            }
        }
    }

    /** The number of the next task. */
    private long made;
    private boolean periodicAfterShutdown;
    private boolean delayedAfterShutdown = true;
    private boolean removeOnCancel;

    public ScheduledThreadPoolExecutor(int corePoolSize) {
        super(corePoolSize, Integer.MAX_VALUE, KEEP_ALIVE_MILLIS, TimeUnit.MILLISECONDS, tasks());
    }

    public ScheduledThreadPoolExecutor(int corePoolSize, ThreadFactory threadFactory) {
        super(corePoolSize, Integer.MAX_VALUE, KEEP_ALIVE_MILLIS, TimeUnit.MILLISECONDS, tasks(), threadFactory);
    }

    public ScheduledThreadPoolExecutor(int corePoolSize, RejectedExecutionHandler handler) {
        super(corePoolSize, Integer.MAX_VALUE, KEEP_ALIVE_MILLIS, TimeUnit.MILLISECONDS, tasks(), handler);
    }

    public ScheduledThreadPoolExecutor(int corePoolSize, ThreadFactory threadFactory,
            RejectedExecutionHandler handler) {
        super(corePoolSize, Integer.MAX_VALUE, KEEP_ALIVE_MILLIS, TimeUnit.MILLISECONDS, tasks(), threadFactory,
                handler);
    }

    /** The work queue. It refuses a {@code Runnable} that has no delay with ClassCastException. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockingQueue<Runnable> tasks() {
        return (BlockingQueue) new DelayQueue<>();
    }

    /** The time after a delay. Half the range keeps any two times' difference within a long. */
    private static long after(long nanos) {
        return System.nanoTime() + Math.max(0, Math.min(nanos, Long.MAX_VALUE / 2));
    }

    // Scheduling.

    protected <V> RunnableScheduledFuture<V> decorateTask(Runnable runnable, RunnableScheduledFuture<V> task) {
        return task;
    }

    protected <V> RunnableScheduledFuture<V> decorateTask(Callable<V> callable, RunnableScheduledFuture<V> task) {
        return task;
    }

    @Override
    public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
        Objects.requireNonNull(command);
        Objects.requireNonNull(unit);
        return submitTask(command, new Task<Void>(command, unit.toNanos(delay), 0, false));
    }

    @Override
    public <V> ScheduledFuture<V> schedule(Callable<V> callable, long delay, TimeUnit unit) {
        Objects.requireNonNull(callable);
        Objects.requireNonNull(unit);
        Task<V> task = new Task<>(callable, unit.toNanos(delay));
        task.queued = Objects.requireNonNull(decorateTask(callable, task));
        accept(task);
        return task.queued;
    }

    @Override
    public ScheduledFuture<?> scheduleAtFixedRate(Runnable command, long initialDelay, long period,
            TimeUnit unit) {
        return repeat(command, initialDelay, period, unit, true);
    }

    @Override
    public ScheduledFuture<?> scheduleWithFixedDelay(Runnable command, long initialDelay, long delay,
            TimeUnit unit) {
        return repeat(command, initialDelay, delay, unit, false);
    }

    private ScheduledFuture<?> repeat(Runnable command, long delay, long period, TimeUnit unit, boolean even) {
        Objects.requireNonNull(command);
        Objects.requireNonNull(unit);
        if (period <= 0) {
            throw new IllegalArgumentException();
        }
        return submitTask(command, new Task<Void>(command, unit.toNanos(delay), unit.toNanos(period), even));
    }

    private ScheduledFuture<?> submitTask(Runnable command, Task<Void> task) {
        task.queued = Objects.requireNonNull(decorateTask(command, task));
        accept(task);
        return task.queued;
    }

    @Override
    public void execute(Runnable command) {
        schedule(command, 0, TimeUnit.NANOSECONDS);
    }

    @Override
    public Future<?> submit(Runnable task) {
        return schedule(task, 0, TimeUnit.NANOSECONDS);
    }

    @Override
    public <T> Future<T> submit(Runnable task, T result) {
        return schedule(Executors.callable(task, result), 0, TimeUnit.NANOSECONDS);
    }

    @Override
    public <T> Future<T> submit(Callable<T> task) {
        return schedule(task, 0, TimeUnit.NANOSECONDS);
    }

    /** A new task goes to the handler instead when the pool is shut down. */
    private void accept(Task<?> task) {
        if (isShut()) {
            reject(task.queued);
        } else {
            letWait(task);
        }
    }

    /**
     * Lets a task wait in the queue. The queue compares tasks, and one of the program's may shut
     * the pool down there. That shutdown did not see this task, so its search is made again.
     */
    private void letWait(Task<?> task) {
        task.waiting = true;
        super.getQueue().add(task.queued);
        if (!mayRun(task.queued)) {
            shuttingDown();
            leaveIfDrained();
        }
        if (task.waiting) {
            startForDelayed();
        }
    }

    private boolean takeOut(Runnable task) {
        return ((DelayQueue<?>) (BlockingQueue<?>) super.getQueue()).removeSame(task);
    }

    // Shutting down.

    /** Whether the pool still runs a task: always until it is shut down, and then by the two policies. */
    private boolean mayRun(RunnableScheduledFuture<?> task) {
        if (!isShut()) {
            return true;
        }
        if (isStopped()) {
            return false;
        }
        return task.isPeriodic() ? periodicAfterShutdown : staysAfterShutdown(task);
    }

    /** "Existing delayed tasks whose delays have not yet elapsed are cancelled", if the policy is false. */
    private boolean staysAfterShutdown(RunnableScheduledFuture<?> task) {
        return delayedAfterShutdown || task.getDelay(TimeUnit.NANOSECONDS) <= 0;
    }

    /** Takes out the tasks the pool will not run, and those that have been cancelled. */
    @Override
    void shuttingDown() {
        for (Object queued : super.getQueue().toArray()) {
            if (queued instanceof RunnableScheduledFuture<?> task && (task.isCancelled() || !mayRun(task))
                    && takeOut(task)) {
                if (task instanceof Task<?> own) {
                    own.waiting = false;
                }
                task.cancel(false);
            }
        }
    }

    private void policyChanged(boolean stops) {
        if (stops && isShut()) {
            shuttingDown();
            leaveIfDrained();
        }
    }

    public void setContinueExistingPeriodicTasksAfterShutdownPolicy(boolean value) {
        boolean stops = periodicAfterShutdown && !value;
        periodicAfterShutdown = value;
        policyChanged(stops);
    }

    public boolean getContinueExistingPeriodicTasksAfterShutdownPolicy() {
        return periodicAfterShutdown;
    }

    public void setExecuteExistingDelayedTasksAfterShutdownPolicy(boolean value) {
        boolean stops = delayedAfterShutdown && !value;
        delayedAfterShutdown = value;
        policyChanged(stops);
    }

    public boolean getExecuteExistingDelayedTasksAfterShutdownPolicy() {
        return delayedAfterShutdown;
    }

    public void setRemoveOnCancelPolicy(boolean value) {
        removeOnCancel = value;
    }

    public boolean getRemoveOnCancelPolicy() {
        return removeOnCancel;
    }

    @Override
    public void shutdown() {
        super.shutdown();
    }

    @Override
    public List<Runnable> shutdownNow() {
        return super.shutdownNow();
    }

    @Override
    public BlockingQueue<Runnable> getQueue() {
        return super.getQueue();
    }
}
