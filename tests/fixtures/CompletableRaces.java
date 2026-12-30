import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * A stage that one source decides leaves no other source keeping it, its function or its result.
 * Every case races against a future that never completes, more often than a small heap could hold
 * the losers, and prints how many dependents that future has before, during and after.
 */
public class CompletableRaces {
    static final int ROUNDS = 256;
    static final ArrayDeque<Runnable> tasks = new ArrayDeque<>();
    static final Executor held = tasks::add;
    static final Executor direct = Runnable::run;

    static byte[] block() {
        return new byte[256 * 1024];
    }

    static CompletableFuture<byte[]> future() {
        return new CompletableFuture<>();
    }

    static int count(CompletableFuture<?> future) {
        return future.getNumberOfDependents();
    }

    static void drain() {
        for (Runnable task; (task = tasks.poll()) != null; ) {
            task.run();
        }
    }

    /** Makes the raced stage of {@code mine} and {@code other}, whose function holds {@code kept}. */
    interface Method {
        CompletableFuture<?> race(CompletableFuture<byte[]> mine, CompletableFuture<byte[]> other,
                byte[] kept, Runnable inside);
    }

    static void method(String name, Method method) {
        for (boolean stopFirst : new boolean[] {false, true}) {
            var stop = future();
            var during = new StringBuilder();
            for (int i = 0; i < ROUNDS; i++) {
                var page = future();
                byte[] kept = block();
                boolean first = i == 0;
                Runnable inside = () -> {
                    kept[0]++;
                    if (first) {
                        during.append(" during ").append(count(stop));
                    }
                };
                var result = stopFirst
                        ? method.race(stop, page, kept, inside)
                        : method.race(page, stop, kept, inside);
                var after = result.thenRun(() -> {
                    if (first) {
                        during.append(" dependent ").append(count(stop));
                    }
                });
                if (first) {
                    during.append("before ").append(count(stop)).append(' ').append(count(page));
                }
                page.complete(block());
                after.join();
            }
            System.out.println(name + " stopFirst " + stopFirst + ": " + during + " after " + count(stop));
        }
    }

    static void methods() {
        method("anyOf", (a, b, kept, inside) -> CompletableFuture.anyOf(a, b).thenApply(v -> kept));
        method("anyOf of three",
                (a, b, kept, inside) -> CompletableFuture.anyOf(a, b, a).thenApply(v -> kept));
        method("applyToEither", (a, b, kept, inside) -> a.applyToEither(b, v -> {
            inside.run();
            return kept;
        }));
        method("applyToEitherAsync", (a, b, kept, inside) -> a.applyToEitherAsync(b, v -> {
            inside.run();
            return kept;
        }));
        method("applyToEitherAsync direct", (a, b, kept, inside) -> a.applyToEitherAsync(b, v -> {
            inside.run();
            return kept;
        }, direct));
        method("acceptEither", (a, b, kept, inside) -> a.acceptEither(b, v -> inside.run()));
        method("acceptEitherAsync", (a, b, kept, inside) -> a.acceptEitherAsync(b, v -> inside.run()));
        method("acceptEitherAsync direct",
                (a, b, kept, inside) -> a.acceptEitherAsync(b, v -> inside.run(), direct));
        method("runAfterEither", (a, b, kept, inside) -> a.runAfterEither(b, inside));
        method("runAfterEitherAsync", (a, b, kept, inside) -> a.runAfterEitherAsync(b, inside));
        method("runAfterEitherAsync direct",
                (a, b, kept, inside) -> a.runAfterEitherAsync(b, inside, direct));
    }

    /** A source that is done, a failed source and a refused task leave nothing either. */
    static void decidedOtherwise() {
        var stop = future();
        var done = CompletableFuture.completedFuture(new byte[1]);
        for (int i = 0; i < ROUNDS; i++) {
            byte[] kept = block();
            done.applyToEither(stop, v -> kept);
            stop.applyToEither(done, v -> kept);
            var failing = future();
            failing.runAfterEither(stop, () -> kept[0]++);
            failing.completeExceptionally(new Error());
            var page = future();
            stop.applyToEitherAsync(page, v -> kept, task -> {
                throw new RejectedExecutionException();
            });
            page.complete(block());
        }
        System.out.println("done, failed and refused: " + count(stop));
        done.applyToEitherAsync(stop, v -> v, held);
        stop.applyToEitherAsync(done, v -> v, held);
        System.out.println("done source, task waiting: " + count(stop));
        drain();
    }

    /** The program settles an {@code Either} result itself, and then one source completes. */
    static void settledByTheProgram(String how, Consumer<CompletableFuture<byte[]>> settle) {
        var stop = future();
        for (int i = 0; i < ROUNDS; i++) {
            var page = future();
            byte[] kept = block();
            var result = page.applyToEither(stop, v -> kept);
            settle.accept(result);
            if (i == 0) {
                System.out.print(how + ": settled " + count(stop) + " " + count(page));
            }
            page.complete(block());
        }
        System.out.println(", then a source " + count(stop));
    }

    static void settledWhileTheTaskWaits() {
        var stop = future();
        for (int i = 0; i < ROUNDS; i++) {
            var page = future();
            byte[] kept = block();
            var result = page.applyToEitherAsync(stop, v -> kept, held);
            page.complete(block());
            if (i == 0) {
                System.out.print("task waiting " + count(stop));
            }
            result.cancel(false);
            if (i == 0) {
                System.out.print(", cancelled " + count(stop));
            }
            drain();
        }
        System.out.println(", task run " + count(stop));
    }

    /** What the JVM keeps stays: these only count, with nothing large held. */
    static void kept() {
        var stop = future();
        var page = future();
        var any = CompletableFuture.anyOf(stop, page);
        any.cancel(false);
        page.complete(new byte[1]);
        System.out.println("cancelled anyOf keeps " + count(stop));

        var left = future();
        var right = future();
        left.thenCombine(right, (l, r) -> l);
        left.thenAcceptBoth(right, (l, r) -> {});
        left.runAfterBoth(right, () -> {});
        CompletableFuture.allOf(left, right);
        left.completeExceptionally(new Error());
        System.out.println("one of two failed keeps " + count(right));

        var source = future();
        source.thenApply(v -> v).cancel(false);
        source.copy().complete(new byte[1]);
        source.thenCompose(v -> future()).cancel(false);
        System.out.println("settled dependents keep " + count(source));
    }

    // Removing a loser's registration leaves its neighbours on the future in place.
    static void neighbors() {
        var loser = new CompletableFuture<Integer>();
        var a = new CompletableFuture<Integer>();
        var b = new CompletableFuture<Integer>();
        var old = loser.thenApply(x -> x + 1);
        var one = loser.applyToEither(a, x -> x);
        var middle = loser.thenApply(x -> x + 2);
        var two = CompletableFuture.anyOf(loser, b, loser);
        var recent = loser.thenApply(x -> x + 3);
        a.complete(7);
        b.complete(8);
        System.out.println("neighbors " + loser.getNumberOfDependents());
        loser.complete(10);
        System.out.println(one.getNow(-1) + " " + two.getNow(-1) + " " + old.getNow(-1) + " "
                + middle.getNow(-1) + " " + recent.getNow(-1));
    }

    public static void main(String[] args) {
        neighbors();
        methods();
        decidedOtherwise();
        settledByTheProgram("cancel", r -> r.cancel(false));
        settledByTheProgram("complete", r -> r.complete(block()));
        settledByTheProgram("completeExceptionally", r -> r.completeExceptionally(new Error()));
        settledByTheProgram("obtrude", r -> r.obtrudeValue(block()));
        settledByTheProgram("completeOnTimeout", r -> r.completeOnTimeout(block(), 0, TimeUnit.NANOSECONDS).join());
        settledWhileTheTaskWaits();
        kept();
    }
}
