package java.util.concurrent;

import java.util.Objects;

/** A {@code Callable} or {@code Runnable} run once, whose outcome threads can wait for. */
public class FutureTask<V> implements RunnableFuture<V> {
    private static final int PENDING = 0;
    private static final int NORMAL = 1;
    private static final int EXCEPTIONAL = 2;
    private static final int CANCELLED = 3;

    private int status;
    private Object outcome;
    /** Null once the task is done. */
    private Callable<V> callable;
    private Thread runner;
    /** Made by the first thread that waits. */
    private Completions waiters;

    public FutureTask(Callable<V> callable) {
        this.callable = Objects.requireNonNull(callable);
    }

    public FutureTask(Runnable runnable, V result) {
        this(Executors.callable(runnable, result));
    }

    @Override
    public boolean isCancelled() {
        return status == CANCELLED;
    }

    @Override
    public boolean isDone() {
        return status != PENDING;
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
        if (status != PENDING) {
            return false;
        }
        status = CANCELLED;
        try {
            if (mayInterruptIfRunning && runner != null) {
                runner.interrupt();
            }
        } finally {
            // The thread's class may override interrupt and throw.
            finish();
        }
        return true;
    }

    @Override
    public V get() throws InterruptedException, ExecutionException {
        if (status == PENDING) {
            waiters().await(this, false, 0);
        }
        return report();
    }

    @Override
    public V get(long timeout, TimeUnit unit)
            throws InterruptedException, ExecutionException, TimeoutException {
        Objects.requireNonNull(unit);
        if (status == PENDING) {
            if (!waiters().await(this, true, unit.toNanos(timeout))) {
                throw new TimeoutException();
            }
        }
        return report();
    }

    @Override
    public State state() {
        switch (status) {
            case NORMAL:
                return State.SUCCESS;
            case EXCEPTIONAL:
                return State.FAILED;
            case CANCELLED:
                return State.CANCELLED;
            default:
                return State.RUNNING;
        }
    }

    protected void done() {
    }

    protected void set(V v) {
        if (status == PENDING) {
            outcome = v;
            status = NORMAL;
            finish();
        }
    }

    protected void setException(Throwable t) {
        if (status == PENDING) {
            outcome = t;
            status = EXCEPTIONAL;
            finish();
        }
    }

    @Override
    public void run() {
        if (status != PENDING || runner != null) {
            return;
        }
        runner = Thread.currentThread();
        try {
            V result;
            try {
                result = callable.call();
            } catch (Throwable thrown) {
                setException(thrown);
                return;
            }
            set(result);
        } finally {
            runner = null;
        }
    }

    /** Runs the task without setting a result, and returns whether it may run again. */
    protected boolean runAndReset() {
        if (status != PENDING || runner != null) {
            return false;
        }
        runner = Thread.currentThread();
        try {
            try {
                callable.call();
            } catch (Throwable thrown) {
                setException(thrown);
            }
        } finally {
            runner = null;
        }
        return status == PENDING;
    }

    @Override
    public String toString() {
        String state;
        switch (status) {
            case NORMAL:
                state = "Completed normally";
                break;
            case EXCEPTIONAL:
                state = "Completed exceptionally: " + outcome;
                break;
            case CANCELLED:
                state = "Cancelled";
                break;
            default:
                state = "Not completed, task = " + callable;
        }
        return super.toString() + "[" + state + "]";
    }

    private Completions waiters() {
        if (waiters == null) {
            waiters = new Completions();
        }
        return waiters;
    }

    private void finish() {
        if (waiters != null) {
            waiters.fireAll();
        }
        callable = null;
        done();
    }

    @SuppressWarnings("unchecked")
    private V report() throws ExecutionException {
        if (status == NORMAL) {
            return (V) outcome;
        }
        if (status == CANCELLED) {
            throw new CancellationException();
        }
        throw new ExecutionException((Throwable) outcome);
    }
}
