import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.TimeUnit;

/**
 * A finished task does not keep alive the pools it is still queued in. Its entries stay counted
 * there, and a task made new again is still found by a join.
 */
public class ForkJoinRetention {
    static final class Counted extends ForkJoinTask<Void> {
        int runs;

        @Override
        public Void getRawResult() {
            return null;
        }

        @Override
        protected void setRawResult(Void value) {
        }

        @Override
        protected boolean exec() {
            runs++;
            return true;
        }
    }

    interface Step {
        void take(Counted task);
    }

    /** A pool that never has a thread, so what it is given stays queued. */
    static ForkJoinPool idle() {
        return new ForkJoinPool(1, ignored -> null, null, false);
    }

    /** Queues a task in two such pools, ends it, and returns all that still leads to them. */
    static List<WeakReference<ForkJoinPool>> queued(String name, Counted task, Step before, Step step) {
        ForkJoinPool a = idle();
        ForkJoinPool b = idle();
        before.take(task);
        a.execute((ForkJoinTask<?>) task);
        b.execute((ForkJoinTask<?>) task);
        step.take(task);
        System.out.println(name + ": queued " + a.getQueuedSubmissionCount() + " "
                + b.getQueuedSubmissionCount() + " done " + task.isDone());
        return List.of(new WeakReference<>(a), new WeakReference<>(b));
    }

    /** Whether the finished task, which stays reachable, keeps either pool alive. */
    static void dropped(String name, Counted task, Step before, Step step) throws Exception {
        List<WeakReference<ForkJoinPool>> pools = queued(name, task, before, step);
        System.out.println(name + ": kept " + kept(pools.get(0)) + " " + kept(pools.get(1)));
        Reference.reachabilityFence(task);
    }

    static boolean kept(WeakReference<?> reference) throws InterruptedException {
        for (int i = 0; i < 200 && reference.get() != null; i++) {
            System.gc();
            Thread.sleep(5);
        }
        return reference.get() != null;
    }

    static void released() throws Exception {
        Step nothing = task -> {
        };
        dropped("completed", new Counted(), nothing, task -> task.complete(null));
        dropped("quietly completed", new Counted(), nothing, task -> task.quietlyComplete());
        dropped("cancelled", new Counted(), nothing, task -> task.cancel(false));
        dropped("failed", new Counted(), nothing, task -> task.completeExceptionally(new Error()));
        dropped("invoked", new Counted(), nothing, task -> task.invoke());
        dropped("done before", new Counted(), task -> task.invoke(), nothing);
        dropped("cancelled before", new Counted(), task -> task.cancel(false), nothing);
        dropped("run elsewhere", new Counted(), nothing, task -> {
            try (ForkJoinPool other = new ForkJoinPool(1)) {
                other.execute((ForkJoinTask<?>) task);
            }
        });
        // Made new again after it finished, the task still leads to neither pool.
        dropped("made new again", new Counted(), nothing, task -> {
            task.quietlyComplete();
            task.reinitialize();
        });
    }

    /** What a worker does with a queued task between finishing it and joining it again. */
    record Way(String name, Step queue) {
    }

    static void joinedAgain(ForkJoinPool pool, Way way) throws Exception {
        pool.submit(() -> {
            Counted task = new Counted();
            way.queue().take(task);
            Counted above = new Counted();
            above.fork();
            long local = ForkJoinTask.getQueuedTaskCount();
            long outside = pool.getQueuedSubmissionCount();
            task.join();
            System.out.println(way.name() + ": before " + local + " " + outside + " after "
                    + ForkJoinTask.getQueuedTaskCount() + " " + pool.getQueuedSubmissionCount()
                    + " runs " + task.runs);
            above.join();
            ForkJoinTask.helpQuiesce();
        }).get(10, TimeUnit.SECONDS);
    }

    static void found(ForkJoinPool pool) throws Exception {
        joinedAgain(pool, new Way("forked", task -> {
            task.fork();
            task.quietlyComplete();
            task.reinitialize();
        }));
        joinedAgain(pool, new Way("forked when done", task -> {
            task.quietlyComplete();
            task.fork();
            task.reinitialize();
        }));
        joinedAgain(pool, new Way("invoked while queued", task -> {
            task.fork();
            task.invoke();
            task.reinitialize();
            task.runs = 0;
        }));
        joinedAgain(pool, new Way("forked again", task -> {
            task.fork();
            task.quietlyComplete();
            task.reinitialize();
            task.fork();
        }));
        // Queued as an outside submission: only that the join ends and the task ran.
        pool.submit(() -> {
            Counted task = new Counted();
            pool.externalSubmit(task);
            task.quietlyComplete();
            task.reinitialize();
            task.join();
            System.out.println("submitted: runs " + task.runs);
        }).get(10, TimeUnit.SECONDS);
        pool.submit(() -> {
            Counted task = new Counted();
            task.fork();
            task.quietlyComplete();
            task.reinitialize();
            boolean unforked = task.tryUnfork();
            System.out.println("unforked " + unforked + " left " + ForkJoinTask.getQueuedTaskCount());
        }).get(10, TimeUnit.SECONDS);
    }

    public static void main(String[] args) throws Exception {
        released();
        try (ForkJoinPool pool = new ForkJoinPool(1)) {
            found(pool);
        }
    }
}
