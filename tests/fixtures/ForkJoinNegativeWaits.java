import java.util.List;
import java.util.concurrent.*;

/** A time limit of zero or less, on every timed wait of a pool and of its tasks. */
public class ForkJoinNegativeWaits {
    static final long[] LIMITS = {0, -1, Long.MIN_VALUE};
    static final TimeUnit[] UNITS = {TimeUnit.NANOSECONDS, TimeUnit.MILLISECONDS, TimeUnit.DAYS};

    interface Wait {
        Object run(long limit, TimeUnit unit) throws Exception;
    }

    static void each(String name, Wait wait) {
        for (long limit : LIMITS) {
            for (TimeUnit unit : UNITS) {
                String got;
                try {
                    got = String.valueOf(wait.run(limit, unit));
                } catch (Exception e) {
                    got = e.getClass().getSimpleName();
                }
                System.out.println(name + " " + limit + " " + unit + ": " + got);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        ForkJoinPool pool = new ForkJoinPool(2);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var busy = pool.submit(() -> {
            started.countDown();
            release.await();
            return null;
        });
        started.await();
        pool.submit(() -> {
            each("worker awaitQuiescence", pool::awaitQuiescence);
            var pending = new CompletableFuture<Integer>();
            each("worker get", pending::get);
            var child = ForkJoinTask.adapt(() -> pending.join()).fork();
            child.tryUnfork();
            each("worker task get", child::get);
            each("worker quietlyJoin", child::quietlyJoin);
        }).get();
        each("outside awaitQuiescence", pool::awaitQuiescence);
        each("outside awaitTermination", pool::awaitTermination);
        each("outside task get", busy::get);
        each("outside quietlyJoin", busy::quietlyJoin);
        each("invokeAll", (limit, unit) -> pool.invokeAll(List.of(() -> 1), limit, unit).size());
        each("invokeAny", (limit, unit) -> pool.invokeAny(List.<Callable<Integer>>of(() -> {
            release.await();
            return 1;
        }), limit, unit));

        var common = ForkJoinPool.commonPool();
        CountDownLatch holds = new CountDownLatch(1);
        var held = common.submit(() -> {
            holds.countDown();
            release.await();
            return null;
        });
        // Until a worker has the task, awaitQuiescence may run it in this thread, which would wait
        // for itself.
        holds.await();
        each("common awaitQuiescence", common::awaitQuiescence);
        each("common awaitTermination", common::awaitTermination);
        release.countDown();
        held.get();
        pool.shutdown();
        System.out.println(pool.awaitTermination(10, TimeUnit.SECONDS));
    }
}
