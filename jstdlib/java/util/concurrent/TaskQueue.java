package java.util.concurrent;

/**
 * The queued work of one worker, or the outside submissions of one pool. It is a linked list, so
 * that a join can take its task out of the middle.
 */
final class TaskQueue {
    final PoolEngine pool;
    Work oldest;
    Work newest;
    int size;

    TaskQueue(PoolEngine pool) {
        this.pool = pool;
    }

    void add(Work work) {
        work.queue = this;
        work.older = newest;
        if (newest == null) {
            oldest = work;
        } else {
            newest.newer = work;
        }
        newest = work;
        size++;
        pool.queued++;
        work.entered();
    }

    void remove(Work work) {
        if (work.older == null) {
            oldest = work.newer;
        } else {
            work.older.newer = work.newer;
        }
        if (work.newer == null) {
            newest = work.older;
        } else {
            work.newer.older = work.older;
        }
        work.older = null;
        work.newer = null;
        work.queue = null;
        size--;
        pool.queued--;
        work.left();
    }
}
