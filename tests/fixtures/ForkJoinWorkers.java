import java.util.ArrayList;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.TimeUnit;

/** Factories, the workers' hooks, handlers, and what stays on a worker between tasks. */
public class ForkJoinWorkers {
    static final class Worker extends ForkJoinWorkerThread {
        final int built;
        Worker(ForkJoinPool pool) {
            super(pool);
            built = getPoolIndex();
        }
        @Override
        protected void onStart() {
            super.onStart();
            System.out.println("  onStart " + (Thread.currentThread() == this) + " " + getPool().getPoolSize());
        }
        @Override
        protected void onTermination(Throwable failure) {
            System.out.println("  onTermination " + failure);
            super.onTermination(failure);
        }
    }

    static void attempt(String what, Callable<Object> call) {
        try {
            System.out.println(what + " = " + call.call());
        } catch (Throwable t) {
            System.out.println(what + " ! " + t.getClass().getSimpleName());
        }
    }

    public static void main(String[] args) throws Exception {
        var plain = new ForkJoinPool(1);
        var thread = (ForkJoinWorkerThread) plain.submit(() -> Thread.currentThread()).get();
        System.out.println(thread.getName() + " index " + (thread.getPoolIndex() >= 0) + " priority "
                + thread.getPriority() + " group " + thread.getThreadGroup().getName() + " daemon "
                + thread.isDaemon() + " queued " + thread.getQueuedTaskCount() + " pool "
                + (thread.getPool() == plain));
        attempt("queued on a worker", () -> plain.submit(() -> {
            ForkJoinTask.adapt(() -> 1).fork();
            ForkJoinTask.adapt(() -> 2).fork();
            return ((ForkJoinWorkerThread) Thread.currentThread()).getQueuedTaskCount();
        }).get());

        var custom = new ForkJoinPool(1, pool -> new Worker(pool), null, false);
        attempt("custom", () -> custom.submit(() -> ((Worker) Thread.currentThread()).built).get());
        custom.close();
        var named = new ForkJoinPool(1, pool -> new ForkJoinWorkerThread(pool) {
            {
                setName("mine-" + getPoolIndex());
            }
        }, null, false);
        attempt("named", () -> named.submit(() -> Thread.currentThread().getName()).get());
        var grouped = new ForkJoinPool(1, pool -> new ForkJoinWorkerThread(new ThreadGroup("own"), pool, false) {},
                null, false);
        attempt("grouped", () -> grouped.submit(() -> Thread.currentThread().getThreadGroup().getName()).get());

        var none = new ForkJoinPool(1, pool -> null, null, false);
        var left = none.submit(() -> 1);
        attempt("null factory", () -> left.get(100, TimeUnit.MILLISECONDS));
        System.out.println("size " + none.getPoolSize() + " queued " + none.getQueuedSubmissionCount());
        var broken = new ForkJoinPool(1, pool -> {
            throw new IllegalStateException("factory");
        }, null, false);
        attempt("throwing factory", () -> broken.submit(() -> 1));

        var failed = new CountDownLatch(1);
        var names = new ArrayList<String>();
        var handled = new ForkJoinPool(1, ForkJoinPool.defaultForkJoinWorkerThreadFactory, (worker, thrown) -> {
            System.out.println("pool handler " + thrown.getMessage());
            failed.countDown();
        }, false);
        handled.execute(() -> {
            names.add(Thread.currentThread().getName());
            throw new IllegalStateException("from execute");
        });
        failed.await();
        handled.submit(() -> names.add(Thread.currentThread().getName())).get();
        System.out.println("same worker " + names.get(0).equals(names.get(1)));
        var recorded = ForkJoinTask.adapt((Runnable) () -> {
            throw new Error("recorded");
        });
        handled.execute(recorded);
        recorded.quietlyJoin();
        System.out.println("executed task " + recorded.state());

        var defaulted = new CountDownLatch(1);
        Thread.setDefaultUncaughtExceptionHandler((worker, thrown) -> {
            System.out.println("default handler " + thrown.getMessage());
            defaulted.countDown();
        });
        plain.execute(() -> {
            throw new IllegalStateException("no pool handler");
        });
        defaulted.await();

        var local = new ThreadLocal<String>();
        plain.submit(() -> local.set("kept")).get();
        attempt("thread local in the next task", () -> plain.submit(() -> local.get()).get());
        plain.close();
    }
}
