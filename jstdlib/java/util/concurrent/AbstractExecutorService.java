package java.util.concurrent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.LockSupport;

public abstract class AbstractExecutorService implements ExecutorService {
    public AbstractExecutorService() {
    }

    protected <T> RunnableFuture<T> newTaskFor(Runnable runnable, T value) {
        return new FutureTask<>(runnable, value);
    }

    protected <T> RunnableFuture<T> newTaskFor(Callable<T> callable) {
        return new FutureTask<>(callable);
    }

    @Override
    public Future<?> submit(Runnable task) {
        Objects.requireNonNull(task, "task");
        RunnableFuture<Void> future = newTaskFor(task, null);
        execute(future);
        return future;
    }

    @Override
    public <T> Future<T> submit(Runnable task, T result) {
        Objects.requireNonNull(task, "task");
        RunnableFuture<T> future = newTaskFor(task, result);
        execute(future);
        return future;
    }

    @Override
    public <T> Future<T> submit(Callable<T> task) {
        Objects.requireNonNull(task, "task");
        RunnableFuture<T> future = newTaskFor(task);
        execute(future);
        return future;
    }

    @Override
    public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks)
            throws InterruptedException {
        return all(tasks, false, 0);
    }

    @Override
    public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks, long timeout,
            TimeUnit unit) throws InterruptedException {
        return all(tasks, true, unit.toNanos(timeout));
    }

    /** Runs every task and waits for each; what has not ended at the time limit is cancelled. */
    private <T> List<Future<T>> all(Collection<? extends Callable<T>> tasks, boolean timed,
            long nanos) throws InterruptedException {
        long end = timed ? deadline(nanos) : 0;
        ArrayList<Future<T>> futures = new ArrayList<>(tasks.size());
        boolean finished = false;
        try {
            for (Callable<T> task : tasks) {
                futures.add(newTaskFor(task));
            }
            for (Future<T> future : futures) {
                // An execute that runs its task here may use up the time.
                if (timed && end - System.nanoTime() <= 0) {
                    return futures;
                }
                execute((RunnableFuture<T>) future);
            }
            for (Future<T> future : futures) {
                if (future.isDone()) {
                    continue;
                }
                try {
                    if (timed) {
                        future.get(end - System.nanoTime(), TimeUnit.NANOSECONDS);
                    } else {
                        future.get();
                    }
                } catch (CancellationException | ExecutionException ignored) {
                    // The caller reads it from the future.
                } catch (TimeoutException e) {
                    return futures;
                }
            }
            finished = true;
            return futures;
        } finally {
            if (!finished) {
                cancelAll(futures);
            }
        }
    }

    /** The {@code nanoTime} at which a wait of {@code nanos} ends. */
    private static long deadline(long nanos) {
        // A limit far below zero would wrap to one far ahead.
        return System.nanoTime() + Math.max(0, nanos);
    }

    private static <T> void cancelAll(List<Future<T>> futures) {
        for (Future<T> future : futures) {
            future.cancel(true);
        }
    }

    @Override
    public <T> T invokeAny(Collection<? extends Callable<T>> tasks)
            throws InterruptedException, ExecutionException {
        try {
            return any(tasks, false, 0);
        } catch (TimeoutException e) {
            throw new AssertionError("a wait with no time limit timed out", e);
        }
    }

    @Override
    public <T> T invokeAny(Collection<? extends Callable<T>> tasks, long timeout, TimeUnit unit)
            throws InterruptedException, ExecutionException, TimeoutException {
        return any(tasks, true, unit.toNanos(timeout));
    }

    /** The tasks of one {@code invokeAny} that have ended, in the order they did. */
    private static final class Ended<T> {
        final ArrayDeque<Future<T>> futures = new ArrayDeque<>();
        final Thread caller = Thread.currentThread();
        boolean collecting = true;

        /** Runs a future from {@code newTaskFor} and notes when its run has ended. */
        final class Task extends FutureTask<Void> {
            private final Future<T> future;

            Task(RunnableFuture<T> future) {
                super(future, null);
                this.future = future;
            }

            @Override
            protected void done() {
                // An executor that cancelled what it was given has ended the task unrun.
                if (isCancelled()) {
                    future.cancel(false);
                }
                if (collecting) {
                    futures.add(future);
                    LockSupport.unpark(caller);
                }
            }
        }
    }

    /**
     * The result of the first task to end with one. The others are cancelled. When none does,
     * the last failure is thrown.
     */
    private <T> T any(Collection<? extends Callable<T>> tasks, boolean timed, long nanos)
            throws InterruptedException, ExecutionException, TimeoutException {
        if (tasks.isEmpty()) {
            throw new IllegalArgumentException("'tasks' is empty");
        }
        long end = timed ? deadline(nanos) : 0;
        Ended<T> ended = new Ended<>();
        ArrayList<Future<T>> futures = new ArrayList<>(tasks.size());
        Iterator<? extends Callable<T>> unsubmitted = tasks.iterator();
        try {
            ExecutionException failure = null;
            for (int left = tasks.size(); left > 0;) {
                Future<T> next = ended.futures.poll();
                if (next == null) {
                    // Another task is made and submitted only while none has ended. The time
                    // limit and an interrupt count once there is only waiting left.
                    if (unsubmitted.hasNext()) {
                        RunnableFuture<T> future = newTaskFor(Objects.requireNonNull(unsubmitted.next()));
                        futures.add(future);
                        execute(ended.new Task(future));
                        continue;
                    }
                    if (Thread.interrupted()) {
                        throw new InterruptedException();
                    }
                    if (timed) {
                        long remaining = end - System.nanoTime();
                        if (remaining <= 0) {
                            throw new TimeoutException();
                        }
                        LockSupport.parkNanos(this, remaining);
                    } else {
                        LockSupport.park(this);
                    }
                    continue;
                }
                left--;
                try {
                    return next.get();
                } catch (ExecutionException e) {
                    failure = e;
                } catch (CancellationException e) {
                    failure = new ExecutionException(e);
                }
            }
            throw failure;
        } finally {
            ended.collecting = false;
            cancelAll(futures);
        }
    }
}
