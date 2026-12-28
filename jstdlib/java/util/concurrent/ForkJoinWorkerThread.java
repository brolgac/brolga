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

    protected void onStart() {
    }

    protected void onTermination(Throwable exception) {
    }

    @Override
    public void run() {
        // A thread the pool did not start, or one run a second time, has no place in it.
        if (!listed || ran) {
            return;
        }
        ran = true;
        Completions.poolThread.set(state);
        Throwable failure = null;
        try {
            onStart();
            pool.runWorker(state);
        } catch (Throwable thrown) {
            failure = thrown;
        }
        try {
            onTermination(failure);
        } finally {
            pool.leave(this);
        }
        if (failure != null) {
            pool.report(state, failure);
        }
    }
}
