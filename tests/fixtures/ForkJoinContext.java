import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.RecursiveTask;
import java.util.stream.IntStream;

/** Where a task runs, and the common pool behind the async stages of CompletableFuture. */
public class ForkJoinContext {
    static final ForkJoinPool own = new ForkJoinPool(2);

    static String here() {
        var thread = Thread.currentThread();
        var pool = ForkJoinTask.getPool();
        return thread.getName().replaceAll("worker-\\d+", "worker-N") + " in=" + ForkJoinTask.inForkJoinPool()
                + " pool=" + (pool == null ? "null" : pool == ForkJoinPool.commonPool() ? "common"
                        : pool == own ? "own" : "other")
                + " daemon=" + thread.isDaemon() + " worker=" + (thread instanceof ForkJoinWorkerThread);
    }

    static final class Where extends RecursiveTask<String> {
        @Override
        protected String compute() {
            return here();
        }
    }

    public static void main(String[] args) throws Exception {
        System.out.println("main: " + here());
        System.out.println("invoke from main: " + new Where().invoke());
        System.out.println("pool.invoke: " + own.invoke(new Where()));
        System.out.println("invoke inside: " + own.submit(() -> new Where().invoke()).get());
        System.out.println("fork inside: " + own.submit(() -> new Where().fork().join()).get());
        System.out.println("common.invoke inside: "
                + own.submit(() -> ForkJoinPool.commonPool().invoke(new Where())).get());
        System.out.println("supplyAsync: " + CompletableFuture.supplyAsync(ForkJoinContext::here).get());
        System.out.println("thenApplyAsync: "
                + CompletableFuture.completedFuture(1).thenApplyAsync(x -> here()).get());
        System.out.println("async inside: "
                + own.submit(() -> CompletableFuture.supplyAsync(ForkJoinContext::here).join()).get());
        System.out.println("fork inside an async stage: "
                + CompletableFuture.supplyAsync(() -> new Where().fork().join()).get());
        System.out.println("parallel stream inside: " + own.submit(() -> IntStream.range(0, 100).parallel()
                .mapToObj(i -> ForkJoinTask.getPool() == own).distinct().toList().toString()).get());
        System.out.println("default executor is the common pool: "
                + (new CompletableFuture<>().defaultExecutor() == ForkJoinPool.commonPool()));
        System.out.println("common parallelism " + (ForkJoinPool.getCommonPoolParallelism()
                == Math.max(1, Runtime.getRuntime().availableProcessors() - 1)));
        var stealing = (ForkJoinPool) Executors.newWorkStealingPool();
        var three = (ForkJoinPool) Executors.newWorkStealingPool(3);
        System.out.println("work stealing " + stealing.getAsyncMode() + " "
                + (stealing.getParallelism() == Runtime.getRuntime().availableProcessors()) + " "
                + three.getParallelism() + " " + three.submit(() -> "ran").get());
        stealing.close();
        three.close();
        own.close();
    }
}
