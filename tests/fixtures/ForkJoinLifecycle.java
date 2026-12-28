import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Constructor checks, counts, shutdown, shutdownNow, close and the common pool. */
public class ForkJoinLifecycle {
    static void attempt(String what, Callable<Object> call) {
        try {
            System.out.println(what + " = " + call.call());
        } catch (ExecutionException e) {
            System.out.println(what + " ! ExecutionException > " + e.getCause().getClass().getSimpleName());
        } catch (Throwable t) {
            System.out.println(what + " ! " + t.getClass().getSimpleName());
        }
    }

    static String text(ForkJoinPool pool) {
        return pool.toString().replaceAll("@\\w+", "@H");
    }

    static String level(ForkJoinPool pool) {
        var text = pool.toString();
        return text.substring(text.indexOf('[') + 1, text.indexOf(','));
    }

    static void quiet(ForkJoinPool pool) {
        while (!pool.isQuiescent() || pool.getActiveThreadCount() != 0) {
            Thread.yield();
        }
    }

    public static void main(String[] args) throws Exception {
        var pool = new ForkJoinPool(2);
        System.out.println(text(pool));
        System.out.println(pool.getParallelism() + " " + pool.getPoolSize() + " " + pool.getStealCount() + " "
                + pool.getQueuedTaskCount() + " " + pool.getQueuedSubmissionCount() + " "
                + pool.hasQueuedSubmissions() + " " + pool.isQuiescent() + " " + pool.getAsyncMode() + " "
                + (pool.getFactory() == ForkJoinPool.defaultForkJoinWorkerThreadFactory) + " "
                + pool.getUncaughtExceptionHandler());
        pool.submit(() -> 1).get();
        quiet(pool);
        System.out.println("used and idle " + pool.isQuiescent());

        var gate = new CountDownLatch(1);
        var started = new CountDownLatch(2);
        var interrupted = new AtomicInteger();
        for (int i = 0; i < 5; i++) {
            pool.execute(() -> {
                started.countDown();
                try {
                    gate.await();
                } catch (InterruptedException e) {
                    interrupted.incrementAndGet();
                }
            });
        }
        started.await();
        while (pool.getRunningThreadCount() != 0) {
            Thread.yield();
        }
        System.out.println("two blocked: " + pool.getPoolSize() + " " + pool.getActiveThreadCount() + " "
                + pool.getQueuedSubmissionCount() + " " + pool.isQuiescent());
        pool.shutdown();
        System.out.println(pool.isShutdown() + " " + pool.isTerminating() + " " + pool.isTerminated() + " "
                + level(pool));
        attempt("execute after shutdown", () -> {
            pool.execute(() -> {});
            return "ok";
        });
        attempt("submit after shutdown", () -> pool.submit(() -> 1));
        attempt("invoke after shutdown", () -> pool.invoke(ForkJoinTask.adapt(() -> 1)));
        attempt("awaitTermination", () -> pool.awaitTermination(10, TimeUnit.MILLISECONDS));
        System.out.println("shutdownNow " + pool.shutdownNow());
        attempt("awaitTermination", () -> pool.awaitTermination(1, TimeUnit.HOURS));
        System.out.println(pool.isTerminated() + " " + pool.getQueuedSubmissionCount() + " " + level(pool)
                + " " + pool.getPoolSize() + " interrupted " + interrupted.get());

        var stopped = new ForkJoinPool(1);
        var never = new CountDownLatch(1);
        var entered = new CountDownLatch(1);
        var running = stopped.submit(() -> {
            entered.countDown();
            never.await();
            return 1;
        });
        entered.await();
        var queued = stopped.submit(() -> 2);
        var stage = CompletableFuture.supplyAsync(() -> 3, stopped);
        System.out.println("shutdownNow " + stopped.shutdownNow());
        stopped.awaitTermination(1, TimeUnit.HOURS);
        attempt("running", () -> running.get());
        attempt("queued", () -> queued.get());
        // Whether the stage ran before the pool stopped is a race on a JVM.
        System.out.println("stage made " + (stage != null));

        var finishing = new ForkJoinPool(1);
        var executed = new AtomicInteger();
        var hold = new CountDownLatch(1);
        var inside = finishing.submit(() -> {
            hold.await();
            var task = ForkJoinTask.adapt(() -> "forked after shutdown");
            task.fork();
            var result = task.join();
            finishing.execute(() -> executed.incrementAndGet());
            return result;
        });
        var waiting = finishing.submit(() -> "queued before shutdown");
        finishing.shutdown();
        hold.countDown();
        System.out.println(inside.get());
        System.out.println(waiting.get());
        System.out.println("terminated " + finishing.awaitTermination(1, TimeUnit.HOURS) + " executed " + executed.get());

        var idle = new ForkJoinPool(2);
        idle.submit(() -> 1).get();
        idle.shutdown();
        System.out.println(idle.awaitTermination(1, TimeUnit.HOURS) + " " + idle.isTerminating() + " "
                + idle.getPoolSize());

        var log = new ArrayList<String>();
        try (var closing = new ForkJoinPool(1)) {
            closing.execute(() -> log.add("first"));
            closing.execute(() -> log.add("second"));
        }
        System.out.println("closed " + log);

        var factory = ForkJoinPool.defaultForkJoinWorkerThreadFactory;
        attempt("new(0)", () -> new ForkJoinPool(0));
        attempt("new(-1)", () -> new ForkJoinPool(-1));
        attempt("new(32768)", () -> new ForkJoinPool(32768));
        attempt("no factory", () -> new ForkJoinPool(1, null, null, false));
        attempt("maximum below parallelism",
                () -> new ForkJoinPool(2, factory, null, false, 0, 1, 1, null, 1, TimeUnit.SECONDS));
        attempt("keep-alive 0",
                () -> new ForkJoinPool(1, factory, null, false, 0, 1, 1, null, 0, TimeUnit.SECONDS));
        attempt("execute null", () -> {
            new ForkJoinPool(1).execute((Runnable) null);
            return 1;
        });
        attempt("setParallelism", () -> {
            var resized = new ForkJoinPool(2);
            return resized.setParallelism(5) + " " + resized.getParallelism();
        });
        attempt("setParallelism(0)", () -> new ForkJoinPool(2).setParallelism(0));
        attempt("invokeAll", () -> new ForkJoinPool(1).invokeAll(List.of(() -> 1, () -> 2)).stream()
                .map(f -> f.resultNow()).toList());
        attempt("invokeAllUninterruptibly", () -> new ForkJoinPool(1)
                .invokeAllUninterruptibly(List.of(() -> 1, () -> 2)).stream().map(f -> f.resultNow()).toList());
        attempt("submissions", () -> {
            var spread = new ForkJoinPool(1);
            var one = spread.externalSubmit(ForkJoinTask.adapt(() -> "external"));
            var two = spread.submit(ForkJoinTask.adapt(() -> "plain"));
            return two.join() + " " + one.join();
        });
        attempt("lazySubmit alone", () -> {
            var lazy = new ForkJoinPool(1).lazySubmit(ForkJoinTask.adapt(() -> "lazy"));
            return lazy.isDone();
        });

        var common = ForkJoinPool.commonPool();
        common.shutdown();
        common.close();
        System.out.println("common " + common.isShutdown() + " " + common.shutdownNow() + " "
                + ForkJoinTask.adapt(() -> "runs").fork().join());
        System.out.println("common quiescent " + common.awaitQuiescence(1, TimeUnit.HOURS) + " terminated "
                + common.awaitTermination(10, TimeUnit.MILLISECONDS));
        int before = ForkJoinPool.getCommonPoolParallelism();
        System.out.println("common setParallelism " + (common.setParallelism(3) == before) + " "
                + common.getParallelism() + " " + ForkJoinPool.getCommonPoolParallelism());
        ForkJoinTask.helpQuiesce();
        System.out.println("helped from outside");
    }
}
