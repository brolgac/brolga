import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/**
 * {@code CompletableFuture} stages on futures completed by the program, with no thread: values,
 * failures and how each stage wraps them. Stages of one future print only after it, since the API
 * leaves their order open.
 */
public class CompletableStages {
    /**
     * The length of the long chains, far past what completing by recursion could take on the
     * stack. A test that collects on every allocation sets it lower, since a run's time then grows
     * with the square of the length.
     */
    static final int CHAIN =
            Integer.parseInt(System.getenv().getOrDefault("CHAIN_LENGTH", "100000"));

    static String name(Throwable thrown) {
        if (thrown == null) {
            return "none";
        }
        String text = thrown.getClass().getSimpleName() + "(" + thrown.getMessage() + ")";
        return thrown.getCause() == null ? text : text + " <- " + thrown.getCause().getClass().getSimpleName();
    }

    static void show(String label, CompletableFuture<?> future) {
        System.out.println(label + ": done " + future.isDone() + " exceptionally "
                + future.isCompletedExceptionally() + " cancelled " + future.isCancelled() + " " + future.state());
        if (!future.isDone()) {
            return;
        }
        try {
            System.out.println("  join " + future.join());
        } catch (CompletionException | CancellationException e) {
            System.out.println("  join threw " + name(e));
        }
        try {
            System.out.println("  get " + future.get());
        } catch (ExecutionException | CancellationException e) {
            System.out.println("  get threw " + name(e));
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
        try {
            System.out.println("  resultNow " + future.resultNow());
        } catch (IllegalStateException e) {
            System.out.println("  no result");
        }
        try {
            System.out.println("  exceptionNow " + name(future.exceptionNow()));
        } catch (IllegalStateException e) {
            System.out.println("  no exception");
        }
    }

    static String text(CompletableFuture<?> future) {
        String whole = future.toString();
        return whole.substring(whole.indexOf('['));
    }

    static void values() {
        CompletableFuture<String> source = new CompletableFuture<>();
        CompletableFuture<Integer> length = source.thenApply(String::length);
        System.out.println(text(source) + " " + source.getNumberOfDependents());
        CompletableFuture<Integer> doubled = length.thenApply(n -> n * 2);
        CompletableFuture<Void> printed = doubled.thenAccept(n -> System.out.println("accept " + n));
        CompletableFuture<Void> ran = printed.thenRun(() -> System.out.println("run after accept"));
        System.out.println("first " + source.complete("hello") + " second " + source.complete("again"));
        show("length", length);
        show("ran", ran);
        System.out.println(text(source) + " " + source.getNumberOfDependents());

        CompletableFuture<String> left = CompletableFuture.completedFuture("L");
        CompletableFuture<String> right = new CompletableFuture<>();
        CompletableFuture<String> both = left.thenCombine(right, String::concat);
        StringBuilder seen = new StringBuilder();
        CompletableFuture<Void> bothAccepted = left.thenAcceptBoth(right, (a, b) -> seen.append(a).append(b));
        CompletableFuture<Void> afterBoth = right.runAfterBoth(left, () -> seen.append('.'));
        System.out.println("both done " + both.isDone());
        right.complete("R");
        show("combine", both);
        System.out.println("accepted " + bothAccepted.isDone() + " " + afterBoth.isDone() + " " + seen.length());

        CompletableFuture<String> pending = new CompletableFuture<>();
        show("applyToEither", pending.applyToEither(left, s -> s + "!"));
        left.acceptEither(pending, s -> System.out.println("either accept " + s));
        pending.runAfterEither(left, () -> System.out.println("after either"));
        show("compose", left.thenCompose(s -> CompletableFuture.completedFuture(s + "+composed")));
        CompletableFuture<String> later = new CompletableFuture<>();
        CompletableFuture<String> composed = left.thenCompose(s -> later);
        System.out.println("composed done " + composed.isDone());
        later.complete("later");
        show("composed", composed);
        show("handle", left.handle((v, e) -> v + " " + name(e)));
        show("whenComplete", left.whenComplete((v, e) -> System.out.println("saw " + v + " " + name(e))));
        show("exceptionally", left.exceptionally(e -> "not used"));
        show("null value", CompletableFuture.completedFuture(null));
        CompletableFuture<String> direct = left.thenApplyAsync(s -> s + " direct", Runnable::run);
        show("direct executor", direct);
        System.out.println(left.getNow("absent") + " " + new CompletableFuture<String>().getNow("absent"));
        System.out.println(left.toCompletableFuture() == left);
        System.out.println(left.copy() == left);
        show("copy", left.copy());
    }

    static void failures() {
        IllegalStateException boom = new IllegalStateException("boom");
        CompletableFuture<String> failed = CompletableFuture.failedFuture(boom);
        show("failed", failed);
        CompletableFuture<String> dependent = failed.thenApply(s -> s + " not run");
        show("dependent", dependent);
        show("async dependent", failed.thenApplyAsync(s -> s, task -> {
            throw new AssertionError("a failure does not reach the executor");
        }));
        show("handle raw", failed.handle((v, e) -> name(e)));
        show("handle wrapped", dependent.handle((v, e) -> name(e)));
        show("recovered", dependent.exceptionally(e -> "recovered from " + name(e)));
        show("recovered later", failed.exceptionallyCompose(e -> CompletableFuture.completedFuture("composed")));
        show("compose failed", CompletableFuture.completedFuture("x")
                .thenCompose(s -> CompletableFuture.<String>failedFuture(new Error("inner"))));
        show("thrown", CompletableFuture.completedFuture("x").thenApply(s -> {
            throw new UnsupportedOperationException("from the function");
        }));
        show("whenComplete passes", failed.whenComplete((v, e) -> System.out.println("saw " + name(e))));
        show("whenComplete throws on success", CompletableFuture.completedFuture("v").whenComplete((v, e) -> {
            throw new ArithmeticException("late");
        }));
        CompletableFuture<String> original = CompletableFuture.failedFuture(new IllegalStateException("original"));
        CompletableFuture<String> observed = original.whenComplete((v, e) -> {
            throw new ArithmeticException("also");
        });
        show("whenComplete throws on failure", observed);
        System.out.println("suppressed " + original.exceptionNow().getSuppressed().length);
        show("combine with failed", CompletableFuture.completedFuture("a").thenCombine(failed, String::concat));
        show("either failed", new CompletableFuture<String>().applyToEither(failed, s -> s));
        CompletableFuture<String> waits = new CompletableFuture<String>().thenCombine(failed, String::concat);
        System.out.println("combine waits for both " + !waits.isDone());

        CompletableFuture<String> wrappedAlready =
                CompletableFuture.failedFuture(new CompletionException("wrapped", new Error("inner")));
        show("wrapped already", wrappedAlready);
        show("rejected", CompletableFuture.completedFuture("x").thenApplyAsync(s -> s, task -> {
            throw new java.util.concurrent.RejectedExecutionException("full");
        }));
        System.out.println(text(failed));
    }

    static void cancels() {
        CompletableFuture<String> source = new CompletableFuture<>();
        CompletableFuture<String> dependent = source.thenApply(s -> {
            System.out.println("not printed");
            return s;
        });
        System.out.println("cancel " + source.cancel(true) + " again " + source.cancel(true)
                + " complete " + source.complete("no"));
        show("cancelled", source);
        show("dependent of cancelled", dependent);
        System.out.println(text(source));
        CompletableFuture<String> skipped = new CompletableFuture<>();
        CompletableFuture<String> target = skipped.thenApply(s -> {
            System.out.println("not printed");
            return s;
        });
        target.cancel(false);
        skipped.complete("value");
        show("cancelled stage", target);
        CompletableFuture<String> obtruded = CompletableFuture.completedFuture("first");
        obtruded.obtrudeValue("second");
        show("obtruded", obtruded);
        obtruded.obtrudeException(new Error("third"));
        show("obtruded again", obtruded);
        System.out.println(new CompletableFuture<String>().completeExceptionally(new Error("e")));
    }

    static void groups() {
        CompletableFuture<String> a = new CompletableFuture<>();
        CompletableFuture<String> b = new CompletableFuture<>();
        CompletableFuture<Void> all = CompletableFuture.allOf(a, b);
        CompletableFuture<Object> any = CompletableFuture.anyOf(a, b);
        all.thenRun(() -> System.out.println("all done"));
        b.complete("b");
        System.out.println("all " + all.isDone() + " any " + any.join());
        a.complete("a");
        show("all", all);
        show("all of nothing", CompletableFuture.allOf());
        System.out.println("any of nothing done " + CompletableFuture.anyOf().isDone());
        show("all with a failure", CompletableFuture.allOf(a, CompletableFuture.failedFuture(new Error("x"))));
        show("any with a failure first",
                CompletableFuture.anyOf(CompletableFuture.failedFuture(new Error("y")), a));

        CompletableFuture<Integer> chain = new CompletableFuture<>();
        CompletableFuture<Integer> end = chain;
        for (int i = 0; i < 2 * CHAIN; i++) {
            end = end.thenApply(n -> n + 1);
        }
        chain.complete(0);
        System.out.println("long chain " + end.join());

        CompletableFuture<Integer> inner = new CompletableFuture<>();
        CompletableFuture<Integer> composed = inner;
        for (int i = 0; i < CHAIN; i++) {
            composed = composed.thenCompose(n -> CompletableFuture.completedFuture(n + 1));
        }
        inner.complete(0);
        System.out.println("long composed chain " + composed.join());
    }

    public static void main(String[] args) {
        values();
        failures();
        cancels();
        groups();
    }
}
