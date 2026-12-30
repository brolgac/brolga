import java.util.concurrent.CompletableFuture;

/** What {@code anyOf} does with null, finished and changed arguments. */
public class AnyOfArguments {
    interface Call { CompletableFuture<Object> make(); }

    static void show(String name, CompletableFuture<?>[] all, CompletableFuture<?>... open) {
        String answer;
        CompletableFuture<Object> any = null;
        try {
            any = CompletableFuture.anyOf(all);
            answer = state(any);
        } catch (Throwable t) {
            answer = "throws " + t.getClass().getSimpleName();
        }
        StringBuilder text = new StringBuilder(name + ": " + answer + ", dependents of the open ones");
        for (CompletableFuture<?> each : open) {
            text.append(' ').append(each.getNumberOfDependents());
        }
        System.out.println(text);
    }

    static String state(CompletableFuture<?> f) {
        return !f.isDone() ? "open" : f.isCompletedExceptionally() ? "failed " + f.handle((v, t) -> t).join()
                : "done " + f.join();
    }

    public static void main(String[] args) {
        CompletableFuture<String> done = CompletableFuture.completedFuture("a");
        CompletableFuture<String> second = CompletableFuture.completedFuture("b");
        CompletableFuture<String> failed = CompletableFuture.failedFuture(new IllegalStateException("x"));
        CompletableFuture<String> open = new CompletableFuture<>();
        show("done, null", new CompletableFuture<?>[] {done, null});
        show("null, done", new CompletableFuture<?>[] {null, done});
        show("open, null", new CompletableFuture<?>[] {open, null}, open);
        show("null, open", new CompletableFuture<?>[] {null, open}, open);
        show("open, null, done", new CompletableFuture<?>[] {open, null, done}, open);
        show("open, done, null", new CompletableFuture<?>[] {open, done, null}, open);
        show("open, done", new CompletableFuture<?>[] {open, done}, open);
        show("done, open", new CompletableFuture<?>[] {done, open}, open);
        show("done, second", new CompletableFuture<?>[] {done, second});
        show("second, done", new CompletableFuture<?>[] {second, done});
        show("open, failed", new CompletableFuture<?>[] {open, failed}, open);
        show("open twice", new CompletableFuture<?>[] {open, open}, open);
        show("empty", new CompletableFuture<?>[0]);
        show("null array", null);

        CompletableFuture<String> first = new CompletableFuture<>();
        CompletableFuture<String> other = new CompletableFuture<>();
        CompletableFuture<?>[] array = {first, other};
        CompletableFuture<Object> any = CompletableFuture.anyOf(array);
        array[0] = null;
        array[1] = null;
        first.complete("kept");
        System.out.println("array changed later: " + state(any) + ", other " + other.getNumberOfDependents());
    }
}
