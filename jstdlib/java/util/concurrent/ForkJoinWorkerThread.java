package java.util.concurrent;

import java.util.Objects;

/**
 * A thread of a {@link ForkJoinPool}, with the queue of the tasks it forks. It is a daemon. Its
 * thread locals are never cleared between tasks.
 */
public class ForkJoinWorkerThread extends Thread {
    final ForkJoinPool pool;
    final TaskQueue queue;
    int index;

    /** Whether the pool lists this thread: from before it starts until it leaves. */
    boolean listed;
    /** Inside {@code helpQuiesce}, with nothing left to run. */
    boolean quieting;
    final PoolEngine.Worker state;
    private boolean ran;
    boolean handlerSet;

    @SuppressWarnings("this-escape") // The daemon and priority setters are final.
    protected ForkJoinWorkerThread(ThreadGroup group, ForkJoinPool pool,
            boolean preserveThreadLocals) {
        Objects.requireNonNull(pool);
        // The common pool's threads inherit no thread locals.
        boolean common = pool == ForkJoinPool.common;
        super(group, null, pool.nextWorkerName(), 0, !common);
        this.pool = pool;
        this.queue = new TaskQueue(pool);
        this.index = pool.freeIndex();
        this.state = new PoolEngine.Worker(pool, this);
        setDaemon(true);
        if (common) {
            setPriority(NORM_PRIORITY);
        }
    }

    protected ForkJoinWorkerThread(ForkJoinPool pool) {
        this(null, pool, true);
    }

    public ForkJoinPool getPool() {
        return pool;
    }

    public int getPoolIndex() {
        return index;
    }

    public int getQueuedTaskCount() {
        return queue.size;
    }

    // By probe, a worker answers with the pool's handler until one is set on the thread.
    @Override
    public UncaughtExceptionHandler getUncaughtExceptionHandler() {
        var own = super.getUncaughtExceptionHandler();
        // The field: by probe the pool's getter, which a program may override, is not asked.
        return handlerSet || own == null || pool.handler == null ? own : pool.handler;
    }

    @Override
    public void setUncaughtExceptionHandler(UncaughtExceptionHandler ueh) {
        handlerSet = true;
        super.setUncaughtExceptionHandler(ueh);
    }

    protected void onStart() {
    }

    protected void onTermination(Throwable exception) {
    }

    @Override
    public void run() {
        if (!listed || ran) {
            return;
        }
        ran = true;
        // Each step catches all it throws, so the pool always hears that the thread is gone. Of the
        // first two steps, the first failure is the one handed on.
        Throwable failure = null;
        try {
            Completions.poolThread.set(state);
            onStart();
            pool.runWorker(state);
        } catch (Throwable thrown) {
            failure = thrown;
        }
        try {
            onTermination(failure);
        } catch (Throwable thrown) {
            failure = failure != null ? failure : thrown;
        }
        try {
            pool.leave(this);
        } catch (Throwable thrown) {
            // By probe, what the factory throws for the next worker is reported in place of it.
            failure = thrown;
        }
        if (failure != null) {
            pool.hand(this, failure, true);
        }
    }
}
