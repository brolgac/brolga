import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.RecursiveAction;
import java.util.concurrent.TimeUnit;

/** The orders one worker runs forked tasks in, and the methods that read its queue. */
public class ForkJoinOrder {
    static final List<String> log = Collections.synchronizedList(new ArrayList<>());

    static final class Leaf extends RecursiveAction {
        final String name;
        Leaf(String name) {
            this.name = name;
        }
        @Override
        protected void compute() {
            log.add(name);
        }
        @Override
        public String toString() {
            return name;
        }
    }

    static final class Queue extends RecursiveAction {
        @Override
        protected void compute() {
            var a = new Leaf("a");
            var b = new Leaf("b");
            var c = new Leaf("c");
            a.fork();
            b.fork();
            c.fork();
            log.add("peek=" + peekNextLocalTask());
            log.add("poll=" + pollNextLocalTask());
            log.add("pollTask=" + pollTask());
            log.add("queued=" + getQueuedTaskCount());
            log.add("submission=" + pollSubmission());
            helpQuiesce();
            log.add("then=" + pollTask() + " " + peekNextLocalTask());
        }
    }

    static void run(ForkJoinPool pool, String what, Runnable body) {
        pool.invoke(ForkJoinTask.adapt(body));
        pool.awaitQuiescence(1, TimeUnit.HOURS);
        System.out.println(what + " " + log);
        log.clear();
    }

    public static void main(String[] args) {
        for (boolean async : new boolean[] {false, true}) {
            var pool = new ForkJoinPool(1, ForkJoinPool.defaultForkJoinWorkerThreadFactory, null, async);
            System.out.println("async " + pool.getAsyncMode());
            run(pool, "helpQuiesce", () -> {
                new Leaf("a").fork();
                new Leaf("b").fork();
                new Leaf("c").fork();
                log.add("forked");
                ForkJoinTask.helpQuiesce();
                log.add("quiet");
            });
            run(pool, "join oldest first", () -> {
                var a = new Leaf("a");
                var b = new Leaf("b");
                var c = new Leaf("c");
                a.fork();
                b.fork();
                c.fork();
                a.join();
                log.add("|");
                b.join();
                c.join();
            });
            run(pool, "join newest first", () -> {
                var a = new Leaf("a");
                var b = new Leaf("b");
                var c = new Leaf("c");
                a.fork();
                b.fork();
                c.fork();
                c.join();
                log.add("|");
                b.join();
                a.join();
            });
            run(pool, "invokeAll two", () -> ForkJoinTask.invokeAll(new Leaf("a"), new Leaf("b")));
            run(pool, "invokeAll three",
                    () -> ForkJoinTask.invokeAll(new Leaf("a"), new Leaf("b"), new Leaf("c")));
            run(pool, "invokeAll list",
                    () -> ForkJoinTask.invokeAll(List.of(new Leaf("a"), new Leaf("b"), new Leaf("c"))));
            run(pool, "tryUnfork", () -> {
                var a = new Leaf("a");
                var b = new Leaf("b");
                a.fork();
                b.fork();
                log.add("queued=" + ForkJoinTask.getQueuedTaskCount() + " " + pool.getQueuedTaskCount());
                log.add("a=" + a.tryUnfork());
                log.add("b=" + b.tryUnfork());
                log.add("a=" + a.tryUnfork());
                log.add("queued=" + ForkJoinTask.getQueuedTaskCount());
                log.add("surplus=" + ForkJoinTask.getSurplusQueuedTaskCount());
            });
            run(pool, "queue reads", () -> new Queue().invoke());
            pool.close();
        }
        System.out.println("outside " + ForkJoinTask.getQueuedTaskCount() + " "
                + ForkJoinTask.getSurplusQueuedTaskCount() + " " + ForkJoinTask.inForkJoinPool());
    }
}
