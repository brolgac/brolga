import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

/**
 * completedStage, failedStage and minimalCompletionStage: the stage offers the methods of
 * CompletionStage and the others throw UnsupportedOperationException.
 */
public class MinimalStages {
    static void show(String label, Callable<Object> call) {
        try {
            System.out.println(label + ": " + call.call());
        } catch (NullPointerException thrown) {
            System.out.println(label + ": threw NullPointerException");
        } catch (Throwable thrown) {
            System.out.println(label + ": threw " + thrown);
        }
    }

    static <T> CompletableFuture<T> asFuture(CompletionStage<T> stage) {
        return (CompletableFuture<T>) stage;
    }

    /** What toString says of the state, without the class, the hash code and the number of dependents. */
    static String state(Object future) {
        String text = future.toString();
        text = text.substring(text.indexOf('['));
        int dependents = text.indexOf(", ");
        return dependents < 0 || text.startsWith("[Completed") ? text : text.substring(0, dependents) + "]";
    }

    static boolean isPlain(Object future) {
        return future.getClass() == CompletableFuture.class;
    }

    static void unsupported(String name, CompletionStage<String> stage) {
        CompletableFuture<String> f = asFuture(stage);
        System.out.println("== " + name);
        show("get", () -> f.get());
        show("get timed", () -> f.get(1, TimeUnit.MILLISECONDS));
        show("join", () -> f.join());
        show("getNow", () -> f.getNow("absent"));
        show("complete", () -> f.complete("other"));
        show("completeExceptionally", () -> f.completeExceptionally(new Exception("x")));
        show("cancel", () -> f.cancel(true));
        show("isDone", () -> f.isDone());
        show("isCancelled", () -> f.isCancelled());
        show("isCompletedExceptionally", () -> f.isCompletedExceptionally());
        show("obtrudeValue", () -> {
            f.obtrudeValue("other");
            return "returned";
        });
        show("obtrudeException", () -> {
            f.obtrudeException(new Exception("x"));
            return "returned";
        });
        show("getNumberOfDependents", () -> f.getNumberOfDependents());
        show("orTimeout", () -> f.orTimeout(1, TimeUnit.HOURS));
        show("completeOnTimeout", () -> f.completeOnTimeout("other", 1, TimeUnit.HOURS));
        show("completeAsync", () -> f.completeAsync(() -> "other"));
        show("completeAsync executor", () -> f.completeAsync(() -> "other", Runnable::run));
        show("resultNow", () -> f.resultNow());
        show("exceptionNow", () -> f.exceptionNow());
        show("state", () -> f.state());
        show("state after", () -> state(f));
    }

    static void dependents(String name, CompletionStage<String> stage) {
        System.out.println("== dependents of " + name);
        CompletableFuture<String> f = asFuture(stage);
        show("thenApply", () -> isPlain(f.thenApply(x -> x)));
        show("thenApplyAsync", () -> isPlain(f.thenApplyAsync(x -> x, Runnable::run)));
        show("thenAccept", () -> isPlain(f.thenAccept(x -> { })));
        show("thenRun", () -> isPlain(f.thenRun(() -> { })));
        show("thenCombine", () -> isPlain(f.thenCombine(CompletableFuture.completedFuture(1), (x, y) -> x)));
        show("thenCompose", () -> isPlain(f.thenCompose(x -> CompletableFuture.completedFuture(1))));
        show("handle", () -> isPlain(f.handle((x, e) -> x)));
        show("whenComplete", () -> isPlain(f.whenComplete((x, e) -> { })));
        show("exceptionally", () -> isPlain(f.exceptionally(e -> "recovered")));
        show("exceptionallyCompose", () -> isPlain(f.exceptionallyCompose(e -> CompletableFuture.completedFuture("recovered"))));
        show("copy", () -> isPlain(f.copy()));
        show("newIncompleteFuture", () -> isPlain(f.newIncompleteFuture()));
        show("minimalCompletionStage", () -> isPlain(f.minimalCompletionStage()));
        show("toCompletableFuture", () -> isPlain(f.toCompletableFuture()));
        show("toCompletableFuture twice", () -> f.toCompletableFuture() == f.toCompletableFuture());
        show("defaultExecutor", () -> f.defaultExecutor() == CompletableFuture.completedFuture(0).defaultExecutor());
        show("a dependent is not done", () -> f.thenApply(x -> x).toCompletableFuture().isDone());
    }

    public static void main(String[] args) throws Exception {
        CompletionStage<String> done = CompletableFuture.completedStage("value");
        CompletionStage<String> failed = CompletableFuture.failedStage(new IllegalStateException("broken"));
        CompletableFuture<String> source = new CompletableFuture<>();
        CompletionStage<String> minimal = source.minimalCompletionStage();

        unsupported("completedStage", done);
        unsupported("failedStage", failed);
        unsupported("minimalCompletionStage", minimal);
        dependents("completedStage", done);
        dependents("failedStage", failed);
        dependents("minimalCompletionStage", minimal);

        System.out.println("== arguments");
        show("failedStage null", () -> CompletableFuture.failedStage(null));
        show("completedStage null", () -> done.toCompletableFuture().join());
        show("completedStage null value", () -> CompletableFuture.completedStage(null).toCompletableFuture().join());
        show("thenApply null", () -> done.thenApply(null));
        show("thenCombine null", () -> done.thenCombine(null, (a, b) -> a));

        System.out.println("== values");
        show("completed", () -> done.toCompletableFuture().join());
        show("completed state", () -> state(done));
        show("completed thenApply", () -> done.thenApply(String::length).toCompletableFuture().join());
        show("completed handle", () -> done.handle((v, e) -> v + " " + e).toCompletableFuture().join());
        show("failed state", () -> state(failed));
        show("failed handle", () -> failed.handle((v, e) -> v + " " + e).toCompletableFuture().join());
        show("failed whenComplete", () -> failed.whenComplete((v, e) -> System.out.println("saw " + e)).toCompletableFuture().join());
        show("failed thenApply", () -> failed.thenApply(x -> x).toCompletableFuture().join());
        show("failed exceptionally", () -> failed.exceptionally(e -> "recovered from " + e).toCompletableFuture().join());
        show("failed toCompletableFuture join", () -> failed.toCompletableFuture().join());
        show("failed toCompletableFuture get", () -> failed.toCompletableFuture().get());
        show("failed toCompletableFuture state", () -> failed.toCompletableFuture().state());
        show("failed wrapped state", () -> state(failed.toCompletableFuture()));
        CompletionStage<String> wrapper = CompletableFuture.failedStage(new CompletionException(new IllegalStateException("inner")));
        show("failed with a CompletionException", () -> wrapper.exceptionally(e -> e.toString()).toCompletableFuture().join());

        System.out.println("== follows its source");
        List<String> log = new java.util.ArrayList<>();
        minimal.thenAccept(v -> log.add("accept " + v));
        minimal.whenComplete((v, e) -> log.add("complete " + v));
        CompletableFuture<String> own = minimal.toCompletableFuture();
        CompletableFuture<String> ownToo = minimal.toCompletableFuture();
        System.out.println("distinct futures: " + (own != ownToo));
        System.out.println("minimal before: " + state(minimal) + " own before: " + state(own));
        System.out.println("source dependents: " + source.getNumberOfDependents());
        System.out.println("own complete: " + own.complete("mine"));
        System.out.println("source after own: " + state(source) + " minimal after own: " + state(minimal) + " other own: " + state(ownToo));
        System.out.println("source complete: " + source.complete("theirs"));
        System.out.println("minimal after: " + state(minimal) + " own: " + own.join() + " other own: " + ownToo.join());
        System.out.println("log " + log);
        source.obtrudeValue("replaced");
        System.out.println("minimal after obtrude: " + minimal.toCompletableFuture().join());

        CompletableFuture<String> failing = new CompletableFuture<>();
        CompletionStage<String> followed = failing.minimalCompletionStage();
        followed.handle((v, e) -> {
            System.out.println("dependent saw " + e);
            return v;
        });
        failing.completeExceptionally(new IllegalArgumentException("source failed"));
        System.out.println("failure: " + state(followed));
        show("failure join", () -> followed.toCompletableFuture().join());
        show("failure get", () -> followed.toCompletableFuture().get());

        CompletableFuture<String> cancelled = new CompletableFuture<>();
        CompletionStage<String> afterCancel = cancelled.minimalCompletionStage();
        cancelled.cancel(true);
        show("cancelled source", () -> afterCancel.exceptionally(e -> e.toString()).toCompletableFuture().join());
        show("cancelled source state", () -> state(afterCancel));
        show("minimal of a failed future", () -> state(cancelled.minimalCompletionStage()));
        show("minimal of a minimal", () -> state(asFuture(done).minimalCompletionStage()));
        show("minimal of a minimal join", () -> asFuture(done).minimalCompletionStage().toCompletableFuture().join());

        System.out.println("== used by other methods");
        show("thenCompose into a stage", () -> CompletableFuture.completedFuture(1).thenCompose(x -> done).join());
        show("thenCombine with a stage", () -> CompletableFuture.completedFuture(1).thenCombine(done, (a, b) -> a + b).join());
        show("applyToEither with a stage", () -> CompletableFuture.completedFuture("one").applyToEither(done, x -> "either " + x).join());
        show("allOf with a stage", () -> CompletableFuture.allOf(asFuture(done)).join());
        show("a composed future that is incomplete", () -> state(minimal.thenCompose(x -> CompletableFuture.completedFuture(1))));
        show("a stage of a stage, after the source", () -> minimal.thenApply(x -> x + "!").toCompletableFuture().join());
        show("a failing function", () -> done.thenApply(x -> {
            throw new IllegalArgumentException("function");
        }).handle((v, e) -> e.toString()).toCompletableFuture().join());
        show("a dependent of a dependent", () -> state(done.thenApply(x -> x).thenApply(x -> x)));
    }
}
