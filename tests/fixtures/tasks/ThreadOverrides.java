import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * Uses every executor with threads whose overridable methods let another thread run, so the
 * compiler lists each library method that calls one.
 */
public class ThreadOverrides {
    static final class Noisy extends Thread {
        Noisy(Runnable work) {
            super(work);
        }

        @Override
        public void start() {
            Thread.yield();
            super.start();
        }

        @Override
        public void interrupt() {
            Thread.yield();
            super.interrupt();
        }

        @Override
        public boolean isInterrupted() {
            Thread.yield();
            return super.isInterrupted();
        }
    }

    static final class NoisyWorker extends ForkJoinWorkerThread {
        NoisyWorker(ForkJoinPool pool) {
            super(pool);
        }

        @Override
        public void start() {
            Thread.yield();
            super.start();
        }

        @Override
        public void interrupt() {
            Thread.yield();
            super.interrupt();
        }

        @Override
        public boolean isInterrupted() {
            Thread.yield();
            return super.isInterrupted();
        }
    }

    /** A future with only the methods it must have, so the interface's defaults are reached. */
    static final class Plain implements Future<String> {
        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            return false;
        }

        @Override
        public boolean isCancelled() {
            return false;
        }

        @Override
        public boolean isDone() {
            return true;
        }

        @Override
        public String get() {
            return "plain";
        }

        @Override
        public String get(long timeout, TimeUnit unit) {
            return get();
        }
    }

    public static void main(String[] args) throws Exception {
        ThreadFactory factory = Noisy::new;
        CompletableFuture<Void> hold = new CompletableFuture<>();
        FutureTask<String> running = new FutureTask<>(hold::join, "held");
        Thread runner = new Noisy(running);
        runner.start();
        Thread.yield();
        System.out.println(running.cancel(true));
        hold.complete(null);
        runner.join();

        ExecutorService[] executors = {
            Executors.newFixedThreadPool(2, factory),
            Executors.newCachedThreadPool(factory),
            Executors.newThreadPerTaskExecutor(factory),
        };
        for (ExecutorService executor : executors) {
            System.out.println(executor.submit(() -> "submitted").get(1, TimeUnit.DAYS));
            System.out.println(executor.shutdownNow().size());
            executor.close();
        }
        try (ExecutorService closed = Executors.newSingleThreadExecutor(factory)) {
            closed.execute(() -> Thread.yield());
        }
        try (ForkJoinPool forks = new ForkJoinPool(2, NoisyWorker::new, null, false)) {
            System.out.println(forks.submit(() -> "forked").get(1, TimeUnit.DAYS));
            System.out.println(forks.shutdownNow().size());
        }
        System.out.println(CompletableFuture.supplyAsync(() -> "pooled").join());
        System.out.println(new CompletableFuture<String>()
                .completeOnTimeout("timed", 1, TimeUnit.MILLISECONDS)
                .get());
        Future<String> plain = new Plain();
        System.out.println(plain.resultNow() + " " + plain.state());
    }
}
