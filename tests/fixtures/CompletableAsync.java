import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Stages that run on the common pool or an executor, waits, and time-outs. */
public class CompletableAsync {
    static String pause(long millis, String value) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
        return value;
    }

    static String where() {
        Thread current = Thread.currentThread();
        return current.getName().replaceAll("worker-[0-9]+", "worker-N") + " daemon " + current.isDaemon();
    }

    /** A future whose own completion by a time-out throws. */
    static final class Hostile extends CompletableFuture<String> {
        final CompletableFuture<Void> tried = new CompletableFuture<>();

        @Override
        public boolean completeExceptionally(Throwable thrown) {
            tried.complete(null);
            throw new IllegalStateException("from an override");
        }
    }

    public static void main(String[] args) throws Exception {
        InheritableThreadLocal<String> local = new InheritableThreadLocal<>();
        local.set("main's");
        System.out.println("on the common pool " + CompletableFuture.supplyAsync(local::get).join());
        System.out.println(CompletableFuture.supplyAsync(CompletableAsync::where).join());
        CompletableFuture.runAsync(() -> System.out.println("runAsync")).join();

        List<CompletableFuture<String>> fanOut = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            int n = i;
            fanOut.add(CompletableFuture.supplyAsync(() -> pause(20 - 2 * n, "part" + n)));
        }
        CompletableFuture.allOf(fanOut.toArray(new CompletableFuture[0])).join();
        StringBuilder parts = new StringBuilder();
        for (CompletableFuture<String> part : fanOut) {
            parts.append(part.join()).append(' ');
        }
        System.out.println(parts.toString().trim());

        // A stage that waits for another must not stall the pool, however few processors there are.
        CompletableFuture<Integer> nested = CompletableFuture.supplyAsync(() ->
                CompletableFuture.supplyAsync(() ->
                        CompletableFuture.supplyAsync(() -> 5).join() + 1).join() + 1);
        System.out.println("nested " + nested.join());

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            CompletableFuture<String> first = CompletableFuture.supplyAsync(() -> pause(10, "one"), executor);
            CompletableFuture<String> second = CompletableFuture.supplyAsync(() -> pause(5, "two"), executor);
            System.out.println(first.thenCombineAsync(second, (a, b) -> a + " " + b, executor).join());
            first.thenAcceptAsync(v -> System.out.println("accepted " + v), executor)
                    .thenRunAsync(() -> System.out.println("then run"), executor)
                    .join();
            System.out.println(first.thenComposeAsync(
                    v -> CompletableFuture.supplyAsync(() -> v + " composed", executor)).get());
            System.out.println(first.handleAsync((v, e) -> v + " handled").get(5, TimeUnit.SECONDS));
            System.out.println(second.applyToEitherAsync(new CompletableFuture<String>(), v -> v).join());
            CompletableFuture<String> own = new CompletableFuture<String>().completeAsync(() -> "completed", executor);
            System.out.println(own.join());
            CompletableFuture<String> thrown = CompletableFuture.supplyAsync(() -> {
                throw new IllegalStateException("on the pool");
            }, executor);
            try {
                thrown.join();
            } catch (CompletionException e) {
                System.out.println(e.getMessage());
            }
            System.out.println(thrown.exceptionallyAsync(e -> "recovered", executor).join());
        }

        ExecutorService closed = Executors.newSingleThreadExecutor();
        closed.close();
        try {
            CompletableFuture.supplyAsync(() -> 1, closed);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            System.out.println("supplyAsync rejected");
        }

        CompletableFuture<String> never = new CompletableFuture<>();
        try {
            never.get(5, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            System.out.println("get timed out, done " + never.isDone());
        }
        try {
            new CompletableFuture<String>().orTimeout(5, TimeUnit.MILLISECONDS).join();
        } catch (CompletionException e) {
            System.out.println(e.getMessage());
        }
        try {
            new CompletableFuture<String>().orTimeout(5, TimeUnit.MILLISECONDS).get();
        } catch (ExecutionException e) {
            System.out.println(e.getMessage());
        }
        System.out.println(new CompletableFuture<String>()
                .completeOnTimeout("on time-out", 5, TimeUnit.MILLISECONDS).join());
        // The stage is added before the time-out starts, so the time-out's thread runs it.
        CompletableFuture<String> expiring = new CompletableFuture<>();
        CompletableFuture<String> reported = expiring.whenComplete((v, e) -> System.out.println(
                Thread.currentThread().getName() + " daemon " + Thread.currentThread().isDaemon()));
        expiring.orTimeout(20, TimeUnit.MILLISECONDS);
        reported.exceptionally(e -> null).join();
        Hostile hostile = new Hostile();
        hostile.orTimeout(5, TimeUnit.MILLISECONDS);
        hostile.tried.join();
        System.out.println(new CompletableFuture<String>()
                .completeOnTimeout("a later time-out still fires", 5, TimeUnit.MILLISECONDS).join());
        CompletableFuture<String> late = new CompletableFuture<>();
        CompletableFuture<String> short1 = new CompletableFuture<String>().completeOnTimeout("b", 10, TimeUnit.MILLISECONDS);
        CompletableFuture<String> long1 = late.orTimeout(1, TimeUnit.HOURS);
        late.complete("in time");
        System.out.println(long1.join() + " " + short1.join());

        CompletableFuture<String> shared = new CompletableFuture<>();
        Thread waiter = new Thread(() -> System.out.println("waiter got " + shared.join()));
        waiter.start();
        while (waiter.getState() != Thread.State.WAITING) {
            Thread.sleep(1);
        }
        System.out.println("waiter is " + waiter.getState() + ", dependents " + shared.getNumberOfDependents());
        shared.complete("it");
        waiter.join();

        Thread interrupted = new Thread(() -> {
            try {
                new CompletableFuture<String>().get();
            } catch (InterruptedException e) {
                System.out.println("get interrupted");
            } catch (ExecutionException e) {
                throw new AssertionError(e);
            }
        });
        interrupted.start();
        Thread.sleep(5);
        interrupted.interrupt();
        interrupted.join();

        Thread.currentThread().interrupt();
        String value = new CompletableFuture<String>().completeOnTimeout("joined", 5, TimeUnit.MILLISECONDS).join();
        System.out.println(value + ", still interrupted " + Thread.interrupted());

        CompletableFuture.runAsync(() -> {
            pause(60_000, "");
            System.out.println("not printed");
        });
        System.out.println("main returns");
    }
}
