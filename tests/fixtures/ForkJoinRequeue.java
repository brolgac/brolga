import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** A task handed to a pool while it is queued, running or done: each hand-over is its own entry. */
public class ForkJoinRequeue {
    /** Counts its runs. One that does not complete stays unfinished after each. */
    static final class Counted extends ForkJoinTask<Void> implements Runnable {
        final AtomicInteger runs = new AtomicInteger();
        private final long millis;
        private final boolean completes;

        Counted(long millis, boolean completes) {
            this.millis = millis;
            this.completes = completes;
        }

        Counted() {
            this(0, true);
        }

        /** A pool that is given the task as a Runnable queues the task, and does not call this. */
        @Override
        public void run() {
            System.out.println("run called");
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
            runs.incrementAndGet();
            nap(millis);
            return completes;
        }
    }

    /** A pool whose one worker stays busy until it is released. */
    static final class Held {
        final ForkJoinPool pool = new ForkJoinPool(1);
        volatile boolean released;
        volatile boolean started;

        /** The worker first does what is given, so what it forks stays in its own queue. */
        Held(Runnable first) {
            pool.execute(() -> {
                first.run();
                started = true;
                while (!released) {
                    nap(1);
                }
            });
            while (!started) {
                nap(1);
            }
        }

        Held() {
            this(() -> {
            });
        }

        /** Lets the worker go, and waits until it has taken every entry. */
        String release() {
            released = true;
            pool.close();
            return "closed";
        }
    }

    interface HandOver {
        void to(ForkJoinPool pool, ForkJoinTask<Void> task) throws Exception;
    }

    record Way(String name, HandOver handOver) {
    }

    static void nap(long millis) {
        long end = System.nanoTime() + millis * 1_000_000;
        while (System.nanoTime() < end) {
            try {
                Thread.sleep(1);
            } catch (InterruptedException e) {
                // A stopped pool interrupts its worker, which stays busy until released.
            }
        }
    }

    static void inWorker(ForkJoinPool pool, Runnable body) throws Exception {
        pool.submit(body).get(10, TimeUnit.SECONDS);
    }

    static List<Way> ways() {
        List<Way> ways = new ArrayList<>();
        ways.add(new Way("invoke", (pool, task) -> pool.invoke(task)));
        ways.add(new Way("execute", (pool, task) -> pool.execute(task)));
        ways.add(new Way("execute runnable", (pool, task) -> pool.execute((Runnable) task)));
        ways.add(new Way("submit", (pool, task) -> pool.submit(task)));
        ways.add(new Way("submit runnable", (pool, task) -> pool.submit((Runnable) task)));
        ways.add(new Way("externalSubmit", (pool, task) -> pool.externalSubmit(task)));
        ways.add(new Way("lazySubmit", (pool, task) -> {
            pool.lazySubmit(task);
            pool.execute(() -> {
            });
        }));
        ways.add(new Way("worker invoke", (pool, task) -> inWorker(pool, () -> task.invoke())));
        ways.add(new Way("worker quietlyInvoke", (pool, task) -> inWorker(pool, () -> task.quietlyInvoke())));
        ways.add(new Way("worker fork join", (pool, task) -> inWorker(pool, () -> {
            task.fork();
            task.join();
        })));
        ways.add(new Way("worker pool invoke", (pool, task) -> inWorker(pool, () -> pool.invoke(task))));
        ways.add(new Way("worker invokeAll", (pool, task) ->
                inWorker(pool, () -> ForkJoinTask.invokeAll(task, new Counted()))));
        ways.add(new Way("worker invokeAll second", (pool, task) ->
                inWorker(pool, () -> ForkJoinTask.invokeAll(new Counted(), task))));
        return ways;
    }

    static String attempt(Way way, ForkJoinPool pool, ForkJoinTask<Void> task) {
        try {
            way.handOver().to(pool, task);
            task.get(10, TimeUnit.SECONDS);
            return "done";
        } catch (Exception e) {
            return e.getClass().getSimpleName();
        }
    }

    static void queuedElsewhere(Way way) throws Exception {
        Counted task = new Counted();
        Held first = new Held();
        first.pool.execute((ForkJoinTask<?>) task);
        try (ForkJoinPool second = new ForkJoinPool(2)) {
            String outcome = attempt(way, second, task);
            long left = first.pool.getQueuedSubmissionCount();
            System.out.println("queued elsewhere, " + way.name() + ": " + outcome + " runs " + task.runs
                    + " left " + left + " " + first.release() + " runs " + task.runs);
        }
    }

    static void forkedElsewhere(Way way) throws Exception {
        Counted task = new Counted();
        Held first = new Held(() -> task.fork());
        try (ForkJoinPool second = new ForkJoinPool(2)) {
            String outcome = attempt(way, second, task);
            long left = first.pool.getQueuedTaskCount();
            System.out.println("forked elsewhere, " + way.name() + ": " + outcome + " runs " + task.runs
                    + " left " + left + " " + first.release() + " runs " + task.runs);
        }
    }

    static void running(Way way) throws Exception {
        Counted task = new Counted(200, true);
        try (ForkJoinPool first = new ForkJoinPool(1); ForkJoinPool second = new ForkJoinPool(2)) {
            first.execute((ForkJoinTask<?>) task);
            while (task.runs.get() == 0) {
                nap(1);
            }
            String outcome = attempt(way, second, task);
            second.awaitQuiescence(10, TimeUnit.SECONDS);
            System.out.println("running, " + way.name() + ": " + outcome + " runs " + task.runs);
        }
    }

    static void done(Way way) throws Exception {
        Counted task = new Counted();
        try (ForkJoinPool pool = new ForkJoinPool(2)) {
            pool.invoke(task);
            System.out.println("done, " + way.name() + ": " + attempt(way, pool, task) + " runs " + task.runs);
        }
    }

    static void cancelled(Way way) throws Exception {
        Counted task = new Counted();
        task.cancel(false);
        try (ForkJoinPool pool = new ForkJoinPool(2)) {
            System.out.println("cancelled, " + way.name() + ": " + attempt(way, pool, task) + " runs " + task.runs);
        }
    }

    static void twice(Way way, boolean completes) throws Exception {
        Counted task = new Counted(0, completes);
        Held held = new Held();
        held.pool.execute((ForkJoinTask<?>) task);
        way.handOver().to(held.pool, task);
        way.handOver().to(held.pool, task);
        long queued = held.pool.getQueuedSubmissionCount();
        String released = held.release();
        System.out.println("twice, " + way.name() + ", completes " + completes + ": queued " + queued + " "
                + released + " runs " + task.runs + " done " + task.isDone());
    }

    static void forkedTwice(boolean completes) throws Exception {
        try (ForkJoinPool pool = new ForkJoinPool(1)) {
            inWorker(pool, () -> {
                Counted task = new Counted(0, completes);
                task.fork();
                task.fork();
                task.fork();
                int forked = ForkJoinTask.getQueuedTaskCount();
                boolean unforked = task.tryUnfork();
                System.out.println("forked three times: " + forked + " tryUnfork " + unforked + " "
                        + ForkJoinTask.getQueuedTaskCount());
                Counted above = new Counted();
                above.fork();
                // A join takes one entry out from under another task. An invoke takes none.
                if (completes) {
                    task.join();
                }
                System.out.println("completes " + completes + ": left " + ForkJoinTask.getQueuedTaskCount()
                        + " runs " + task.runs);
                ForkJoinTask.helpQuiesce();
                System.out.println("helped: left " + ForkJoinTask.getQueuedTaskCount() + " runs " + task.runs);
                Counted invoked = new Counted(0, completes);
                invoked.fork();
                if (completes) {
                    invoked.quietlyInvoke();
                }
                System.out.println("invoked while forked: left " + ForkJoinTask.getQueuedTaskCount()
                        + " runs " + invoked.runs);
                ForkJoinTask.helpQuiesce();
            });
        }
    }

    /** A worker of another pool that only joins waits for the pool that has the task. */
    static void joinedElsewhere() throws Exception {
        Counted task = new Counted();
        Held first = new Held();
        first.pool.execute((ForkJoinTask<?>) task);
        try (ForkJoinPool second = new ForkJoinPool(1)) {
            ForkJoinTask<?> joiner = second.submit(() -> task.join());
            nap(100);
            System.out.println("joined elsewhere: done " + joiner.isDone() + " runs " + task.runs);
            first.released = true;
            joiner.get(10, TimeUnit.SECONDS);
            System.out.println("released: runs " + task.runs + " " + first.release());
        }
    }

    /** Cancelling or stopping ends the task, and the other pool's entry stays until it is taken. */
    static void endedWhileQueued(boolean stopped) {
        Counted task = new Counted();
        Held first = new Held();
        Held second = new Held();
        first.pool.execute((ForkJoinTask<?>) task);
        second.pool.execute((ForkJoinTask<?>) task);
        if (stopped) {
            first.pool.shutdownNow();
        } else {
            task.cancel(false);
        }
        System.out.println((stopped ? "stopped" : "cancelled") + " while queued: cancelled " + task.isCancelled()
                + " left " + second.pool.getQueuedSubmissionCount() + " " + second.release() + " "
                + first.release() + " runs " + task.runs);
    }

    public static void main(String[] args) throws Exception {
        List<Way> ways = ways();
        for (Way way : ways) {
            queuedElsewhere(way);
        }
        for (Way way : ways) {
            forkedElsewhere(way);
        }
        for (Way way : ways) {
            running(way);
        }
        for (Way way : ways) {
            done(way);
        }
        for (Way way : ways) {
            cancelled(way);
        }
        for (Way way : ways.subList(1, 7)) {
            twice(way, true);
            twice(way, false);
        }
        forkedTwice(true);
        forkedTwice(false);
        joinedElsewhere();
        endedWhileQueued(false);
        endedWhileQueued(true);
    }
}
